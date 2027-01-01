package com.pylotlight.actwire

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** An explicit, foreground-only self-update. Android always owns installation consent. */
class UpdatesActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var update: Button
    private lateinit var check: Button
    private lateinit var cancel: Button
    private lateinit var progress: ProgressBar
    private lateinit var history: LinearLayout
    private var candidate: UpdatePolicy.Release? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val stopped = AtomicBoolean(false)
    private val cancelled = AtomicBoolean(false)
    private var busy = false
    private var foreground = false
    private var sessionId = -1
    private var installerShown = false
    private var installedCode = 0L
    private var installedName = ""
    private val cache get() = File(filesDir, "release-history.json")

    companion object {
        internal var active = WeakReference<UpdatesActivity>(null)
        internal const val INSTALL_RESULT = "com.pylotlight.actwire.UPDATE_RESULT"
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val info = packageManager.getPackageInfo(packageName, 0)
        installedCode = info.longVersionCode
        installedName = info.versionName ?: installedCode.toString()
        val (scroll, body) = RubyUi.page(this)
        val header = RubyUi.row(this)
        header.addView(RubyUi.heading(this, "Updates"), RubyUi.weighted())
        header.addView(RubyUi.quiet(this, "Back").apply { setOnClickListener { finish() } })
        RubyUi.add(body, header)
        val card = RubyUi.card(this, accent = true)
        RubyUi.add(card, RubyUi.text(this, "INSTALLED", 12, RubyUi.ruby, true))
        RubyUi.add(card, RubyUi.heading(this, "v$installedName", 24), 4)
        status = RubyUi.text(this, "Check for the latest stable Android release.", 14, RubyUi.secondary).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        RubyUi.add(card, status, 8)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        RubyUi.add(card, progress, 8)
        check = RubyUi.button(this, "Check for updates", true)
        RubyUi.add(card, check, 16)
        check.setOnClickListener { refresh() }
        update = RubyUi.button(this, "Download & install", true).apply { visibility = View.GONE }
        RubyUi.add(card, update, 8)
        update.setOnClickListener { beginUpdate() }
        cancel = RubyUi.button(this, "Cancel download").apply { visibility = View.GONE }
        RubyUi.add(card, cancel, 8)
        cancel.setOnClickListener {
            cancelled.set(true)
            cancel.isEnabled = false
            status.text = "Cancelling…"
        }
        RubyUi.add(card, RubyUi.text(this, "In-place updates keep app data. The ruby pauses during installation. Android may ask you to allow installs from Actwire once, then confirm the update.", 12, RubyUi.muted), 12)
        RubyUi.add(body, card, 16)
        RubyUi.section(body, "Changelog")
        history = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        RubyUi.add(body, history, 8)
        setContentView(scroll)
        val cached = runCatching {
            if (!cache.isFile || cache.length() > UpdatePolicy.MAX_HISTORY) error("no cache")
            UpdatePolicy.parse(cache.readText())
        }.getOrNull()
        val bundled = runCatching {
            assets.open("release-history.json").bufferedReader().use { UpdatePolicy.parse(it.readText()) }
        }.getOrDefault(emptyList())
        showHistory(if (!cached.isNullOrEmpty()) cached else bundled)
        refresh()
    }

    private fun showHistory(releases: List<UpdatePolicy.Release>) {
        history.removeAllViews()
        if (releases.isEmpty()) {
            RubyUi.add(history, RubyUi.text(this, "No release notes available. Check again when online.", 14, RubyUi.secondary))
            return
        }
        releases.forEach { release ->
            val row = RubyUi.card(this)
            val label = when {
                release.code == installedCode -> " · Installed"
                release.code > installedCode -> " · Newer"
                else -> ""
            }
            RubyUi.add(row, RubyUi.heading(this, release.tag + label, 18))
            RubyUi.add(row, RubyUi.text(this, release.date, 12, RubyUi.muted), 4)
            // Untrusted release text is deliberately plain text, never WebView/HTML or clickable markup.
            val notes = release.notes.ifBlank { "No release notes supplied." }
                .lineSequence().joinToString("\n") { line ->
                    when {
                        line.startsWith("#") -> line.trimStart('#').trimStart()
                        line.startsWith("- ") -> "• " + line.drop(2)
                        else -> line
                    }.replace("**", "").replace("`", "")
                }
            RubyUi.add(row, RubyUi.text(this, notes, 14, RubyUi.secondary).apply {
                setTextIsSelectable(true)
            }, 8)
            RubyUi.add(history, row, if (history.childCount == 0) 0 else 12)
        }
    }

    private fun ui(block: () -> Unit) = runOnUiThread { if (!stopped.get() && !isFinishing) block() }
    private fun setBusy(value: Boolean) {
        busy = value
        check.isEnabled = !value
        update.isEnabled = !value
    }

    private fun refresh() {
        if (busy) return
        candidate = null
        update.visibility = View.GONE
        setBusy(true)
        status.text = "Checking GitHub…"
        worker.execute {
            try {
                val json = UpdateTransport.history()
                val releases = UpdatePolicy.parse(json)
                if (releases.isEmpty()) throw IOException("No stable releases returned.")
                // A cache is for browsing release notes only, never an install source.
                val tmp = File(filesDir, "release-history.tmp")
                runCatching { tmp.writeText(json); tmp.renameTo(cache) }
                tmp.delete()
                ui {
                    showHistory(releases)
                    val newer = UpdatePolicy.latest(releases, installedCode)
                    candidate = newer?.takeIf { it.asset != null }
                    status.text = when {
                        newer == null -> "You're up to date. Checked just now."
                        newer.asset == null -> "${newer.tag} is published, but its verified APK is not available yet."
                        else -> "${newer.tag} is available · ${String.format(java.util.Locale.ROOT, "%.1f", newer.asset.size / 1048576.0)} MB"
                    }
                    update.visibility = if (candidate != null) View.VISIBLE else View.GONE
                    update.text = "Download & install ${newer?.tag.orEmpty()}"
                    setBusy(false)
                }
            } catch (e: Exception) { ui {
                status.text = "Couldn't check for updates. Release notes shown may be offline. ${e.message.orEmpty().take(160)}"
                setBusy(false)
            } }
        }
    }

    private fun signers(info: android.content.pm.PackageInfo): Set<String> =
        info.signingInfo?.apkContentsSigners?.map { UpdateTransport.sha256(it.toByteArray()) }?.toSet() ?: emptySet()

    private fun beginUpdate() {
        val release = candidate ?: return
        val artifact = release.asset ?: return
        if (busy || !foreground) return
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        if (runCatching { signers(packageManager.getPackageInfo(packageName, flags)) }.getOrNull() != setOf(UpdatePolicy.CERT)) {
            status.text = "This build uses a different signing identity. Install an update signed with this build’s own key."
            return
        }
        if (!packageManager.canRequestPackageInstalls()) {
            status.text = "Allow installs from Actwire, then return and tap Download & install again."
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            } catch (_: Exception) { status.text = "Android cannot open install permission settings." }
            return
        }
        // Never interrupt an active voice session silently: this is explained by the status
        // and is triggered only by the user's explicit download/install button.
        stopService(Intent(this, CaptureService::class.java))
        setBusy(true)
        cancelled.set(false)
        cancel.isEnabled = true
        cancel.visibility = View.VISIBLE
        progress.progress = 0
        progress.visibility = View.VISIBLE
        status.text = "Downloading ${release.tag}… Ruby paused for update."
        worker.execute {
            var temporary: File? = null
            var created = -1
            try {
                val file = File.createTempFile("actwire-update-", ".apk", cacheDir).also { temporary = it }
                UpdateTransport.download(artifact, file, { cancelled.get() || stopped.get() }) { percent ->
                    ui { progress.progress = percent }
                }
                val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                val installed = packageManager.getPackageInfo(packageName, flags)
                val archive = packageManager.getPackageArchiveInfo(file.absolutePath, flags)
                    ?: throw IOException("Android could not read the APK.")
                if (!UpdatePolicy.validPackage(release, installed.longVersionCode, archive.longVersionCode, archive.versionName,
                        archive.packageName, signers(archive), signers(installed))) {
                    throw IOException("APK package, version or signing certificate did not match this installation.")
                }
                if (cancelled.get() || stopped.get()) throw IOException("Download cancelled.")
                ui { status.text = "APK verified. Preparing Android installer…" }
                val installer = packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(packageName)
                    setSize(artifact.size)
                    setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                }
                created = installer.createSession(params)
                installer.openSession(created).use { session ->
                    session.openWrite("base.apk", 0, artifact.size).use { output ->
                        file.inputStream().use { input ->
                            val buf = ByteArray(65536)
                            while (true) {
                                if (cancelled.get() || stopped.get()) throw IOException("Download cancelled.")
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                            }
                        }
                        session.fsync(output)
                    }
                }
                val readySession = created
                // Transfer responsibility for the staged session to this activity on the UI thread.
                runOnUiThread {
                    if (stopped.get() || cancelled.get() || !foreground || isFinishing ||
                        CaptureService.current != null || !packageManager.canRequestPackageInstalls()) {
                        runCatching { installer.abandonSession(readySession) }
                        if (!stopped.get() && !isFinishing) finished("Update paused. Return here and retry.")
                    } else {
                        try {
                            sessionId = readySession
                            installerShown = false
                            cancel.visibility = View.GONE
                            status.text = "Waiting for Android's installation confirmation…"
                            val callback = Intent(this, UpdateInstallReceiver::class.java).setAction(INSTALL_RESULT)
                            val intent = PendingIntent.getBroadcast(this, readySession, callback,
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                            installer.openSession(readySession).use { it.commit(intent.intentSender) }
                        } catch (_: Exception) {
                            runCatching { installer.abandonSession(readySession) }
                            sessionId = -1
                            finished("Couldn't start Android installer. Try again.")
                        }
                    }
                }
                created = -1
            } catch (e: Exception) {
                if (created >= 0) runCatching { packageManager.packageInstaller.abandonSession(created) }
                ui { finished(if (cancelled.get()) "Download cancelled." else "Update failed: ${e.message.orEmpty().take(160)}") }
            } finally { temporary?.delete() }
        }
    }

    internal fun installStatus(id: Int, result: Int, confirmation: Intent?) {
        if (id != sessionId) {
            if (result == PackageInstaller.STATUS_PENDING_USER_ACTION) runCatching { packageManager.packageInstaller.abandonSession(id) }
            return
        }
        if (result == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            if (installerShown) return
            if (!foreground || stopped.get() || confirmation == null) {
                runCatching { packageManager.packageInstaller.abandonSession(id) }
                sessionId = -1
                finished("Return to Updates and try again to confirm the install.")
                return
            }
            installerShown = true
            try { startActivity(confirmation) }
            catch (_: Exception) {
                runCatching { packageManager.packageInstaller.abandonSession(id) }
                sessionId = -1
                finished("Android couldn't display the installer.")
            }
        } else {
            sessionId = -1
            finished(if (result == PackageInstaller.STATUS_SUCCESS) "Update installed. Open Actwire again."
            else if (result == PackageInstaller.STATUS_FAILURE_ABORTED) "Installation cancelled."
            else "Android rejected the update (status $result). Existing installation is unchanged.")
        }
    }

    private fun finished(message: String) {
        progress.visibility = View.GONE
        cancel.visibility = View.GONE
        status.text = message
        setBusy(false)
    }
    override fun onResume() {
        super.onResume()
        foreground = true
        active = WeakReference(this)
    }
    override fun onPause() { foreground = false; super.onPause() }
    override fun onDestroy() {
        stopped.set(true)
        cancelled.set(true)
        if (active.get() === this) active.clear()
        if (sessionId >= 0 && !installerShown) runCatching { packageManager.packageInstaller.abandonSession(sessionId) }
        worker.shutdownNow()
        super.onDestroy()
    }
}

/** Explicit, non-exported destination for PackageInstaller's mutable status callback. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != UpdatesActivity.INSTALL_RESULT) return
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (id < 0) return
        val result = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val activity = UpdatesActivity.active.get()
        if (activity != null) {
            activity.installStatus(id, result, intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        } else if (result == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            runCatching { context.packageManager.packageInstaller.abandonSession(id) }
        }
    }
}
