package com.pylotlight.actwire

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import android.widget.LinearLayout
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Platform-only capture and window lifecycle, after visible-activity opt-in. */
class CaptureService : Service() {
    companion object {
        const val ENABLE = "com.pylotlight.actwire.ENABLE"
        const val DISABLE = "com.pylotlight.actwire.DISABLE"
        internal const val FIXTURE_TOGGLE = "com.pylotlight.actwire.FIXTURE_TOGGLE"
        internal var current: CaptureService? = null
            private set
        private const val CHANNEL = "actwire_capture"
        private const val NOTIFICATION = 73
        private const val MAX_CAPTURE_MS = 30_000L
    }
    private val main = Handler(Looper.getMainLooper())
    private var handle = 0L
    private var windows: WindowManager? = null
    private var chip: StatusChip? = null
    private var overlayRoot: LinearLayout? = null
    private var proposalPanel: ProposalPanel? = null
    private var pending: ClickProposal? = null
    private var expiry: Runnable? = null
    private var hideResult: Runnable? = null
    private var capture: Capture? = null
    private var foreground = false
    private var receiverRegistered = false
    private var shuttingDown = false
    private var transcript = ""
    private var lastLevel = 0
    private var expanded = false
    private var activeFixture: CommandTestActivity? = null

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) stopSelf()
        }
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == DISABLE) {
            stopSelf()
            return START_NOT_STICKY
        }
        val fixtureToggle = intent?.action == FIXTURE_TOGGLE
        val fixture = if (fixtureToggle) CommandTestActivity.current else null
        if (fixtureToggle && fixture == null) {
            if (!foreground) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action != ENABLE && !fixtureToggle) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (foreground) {
            if (fixture != null) {
                if (activeFixture !== fixture) showFixture(fixture)
                toggle()
            }
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this) ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
            (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
        ) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            Native.ensureLoaded()
            handle = Native.open()
            check(handle != 0L) { "Blood listener unavailable" }
            val manager = getSystemService(NotificationManager::class.java)!!
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Actwire floating control", NotificationManager.IMPORTANCE_LOW))
            val n = notification(Native.IDLE)
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(NOTIFICATION, n)
            foreground = true
            current = this
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, filter, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(screenOff, filter)
            receiverRegistered = true
            showChip()
            CommandTestActivity.current?.let { showFixture(it) }
            update(0)
            if (fixtureToggle && activeFixture === fixture) toggle()
        } catch (e: RuntimeException) {
            startupFailed()
        } catch (e: LinkageError) {
            startupFailed()
        }
        return START_NOT_STICKY
    }
    private fun startupFailed() {
        Toast.makeText(this, "Cannot start Actwire floating control", Toast.LENGTH_LONG).show()
        stopSelf()
    }
    private fun showChip() {
        val context = if (Build.VERSION.SDK_INT >= 30)
            createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null) else this
        val manager = checkNotNull(context.getSystemService(WindowManager::class.java)) { "Window manager unavailable" }
        windows = manager
        val view = StatusChip(context, ::toggle)
        chip = view
        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        overlayRoot = root
        root.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 64)))
        val panel = ProposalPanel(context, ::confirmProposal, ::cancelProposal, ::openVoiceSetup)
        proposalPanel = panel
        root.addView(panel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) {
                // A visible stop control is mandatory while recording.
                if (!shuttingDown) stopSelf()
            }
        })
        val params = WindowManager.LayoutParams(
            minOf(dp(context, 336), context.resources.displayMetrics.widthPixels - dp(context, 32)).coerceAtLeast(dp(context, 228)), WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(context, 12)
            title = "Actwire microphone control"
        }
        manager.addView(root, params)
    }
    private fun fixtureOverlayHidden(hidden: Boolean) {
        overlayRoot?.let { root ->
            val params = root.layoutParams as? WindowManager.LayoutParams ?: return@let
            if (hidden) params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            else params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            root.visibility = if (hidden) View.GONE else View.VISIBLE
            try { windows?.updateViewLayout(root, params) }
            catch (_: RuntimeException) { stopSelf() }
        }
    }
    internal fun showFixture(activity: CommandTestActivity) {
        if (CommandTestActivity.current !== activity || !foreground || shuttingDown) return
        if (activeFixture !== activity) {
            // Never carry a pending capture or action from a different foreground screen into the test.
            capture?.requestStop(discardSpeech = true)
            clearProposal()
            transcript = ""
            activeFixture = activity
        }
        fixtureOverlayHidden(true)
        update(lastLevel)
    }
    internal fun hideFixture(activity: CommandTestActivity) {
        if (activeFixture !== activity) return
        capture?.requestStop(discardSpeech = true)
        clearProposal()
        activeFixture = null
        transcript = ""
        if (!shuttingDown) fixtureOverlayHidden(false)
        update(0)
    }
    internal fun confirmFixture(activity: CommandTestActivity) {
        if (activeFixture === activity && CommandTestActivity.current === activity) confirmProposal()
    }
    internal fun cancelFixture(activity: CommandTestActivity) {
        if (activeFixture === activity && CommandTestActivity.current === activity) cancelProposal()
    }
    private fun dp(context: Context, value: Int) = Math.round(context.resources.displayMetrics.density * value)
    private fun notification(phase: Int): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val settings = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(this, 2, Intent(this, CaptureService::class.java).setAction(DISABLE), flags)
        val detail = when (phase) {
            Native.LISTENING -> "Listening (max. 30 seconds) — stop any time"
            Native.REQUESTING -> "Preparing local speech model / starting microphone"
            Native.FAILED -> "Local speech or microphone unavailable"
            Native.PROCESSING -> "Finishing local transcription; microphone off"
            else -> "Armed; microphone off until you tap the floating chip"
        }
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_actwire)
            .setContentTitle("Actwire").setContentText(detail).setContentIntent(settings)
            .addAction(R.drawable.ic_stat_actwire, "Disable / stop", stop).setOngoing(true).setOnlyAlertOnce(true).build()
    }
    private fun update(level: Int) {
        if (handle == 0L) return
        lastLevel = level
        val phase = Native.phase(handle)
        chip?.let { view ->
            val shouldExpand = transcript.isNotEmpty() || phase == Native.LISTENING || phase == Native.PROCESSING || phase == Native.REQUESTING
            if (expanded != shouldExpand) {
                expanded = shouldExpand
                view.layoutParams = (view.layoutParams as LinearLayout.LayoutParams).apply {
                    height = dp(view.context, if (expanded) 128 else 64)
                }
            }
            view.update(phase, level, transcript)
        }
        activeFixture?.let { fixture ->
            fixture.captureUpdate(phase, transcript)
            pending?.let { fixture.showProposal(it) }
        }
    }
    private fun updatePhase() {
        update(0)
        if (foreground && handle != 0L)
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION, notification(Native.phase(handle)))
    }
    private fun toggle() {
        if (shuttingDown || handle == 0L) return
        capture?.let { it.requestStop(); return }
        // Tapping the listening chip while a proposal is pending never confirms it.
        if (pending != null) { cancelProposal(); return }
        clearProposal()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return
        }
        val epoch = Native.request(handle)
        if (epoch == 0L) return
        val session = Capture(epoch)
        transcript = ""
        capture = session
        updatePhase()
        Thread(session, "actwire-pcm").start()
    }
    private fun clearProposal() {
        expiry?.let { main.removeCallbacks(it) }
        hideResult?.let { main.removeCallbacks(it) }
        expiry = null
        hideResult = null
        pending = null
        proposalPanel?.clear()
        activeFixture?.clearProposal()
    }
    private fun reportProposal(message: String) {
        clearProposal()
        proposalPanel?.result(message)
        activeFixture?.showResult(message)
        val task = Runnable { proposalPanel?.clear(); activeFixture?.clearProposal(); hideResult = null }
        hideResult = task
        main.postDelayed(task, 6_000L)
    }
    private fun maybePropose(finalText: String) {
        // Only a valid command/no_match from Blood with no candidates can read the tree.
        if (shuttingDown || capture != null || handle == 0L) return
        if (!ClickDecision.preflight(finalText)) return
        val service = ActwireAccessibilityService.current
        val setupState = AccessibilitySetup.state(this)
        if (service == null || setupState != AccessibilitySetup.State.CONNECTED) {
            showVoiceSetup(setupState)
            return
        }
        val result = try { service.propose(finalText) }
            catch (_: Exception) { ProposalResult(null, "Cannot read an eligible control. Nothing clicked.") }
        val proposal = result.proposal
        if (proposal == null) { reportProposal(result.message); return }
        clearProposal()
        pending = proposal
        proposalPanel?.proposal(proposal)
        activeFixture?.showProposal(proposal)
        val task = Runnable {
            if (pending === proposal) reportProposal("Proposal expired. Nothing clicked.")
        }
        expiry = task
        main.postDelayed(task, (proposal.expiresAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
    }
    private fun showVoiceSetup(state: AccessibilitySetup.State) {
        clearProposal()
        proposalPanel?.setupRequired(state)
        activeFixture?.showSetup(state)
        val task = Runnable { proposalPanel?.clear(); activeFixture?.clearProposal(); hideResult = null }
        hideResult = task
        main.postDelayed(task, 20_000L)
    }
    private fun openVoiceSetup() {
        // An explicit user tap opens the public system Settings screen. The command is not queued.
        clearProposal()
        if (!AccessibilitySetup.openSettings(this)) reportProposal("Open Android Accessibility settings manually. No command was queued.")
    }
    private fun cancelProposal() { reportProposal("Cancelled. Nothing clicked.") }
    private fun confirmProposal() {
        val proposal = pending ?: return
        // Consume the proposal before dispatch; the panel is still visible during re-resolution.
        pending = null
        expiry?.let { main.removeCallbacks(it) }
        expiry = null
        val service = ActwireAccessibilityService.current
        val answer = if (service == null || shuttingDown || capture != null || AccessibilitySetup.state(this) != AccessibilitySetup.State.CONNECTED) "Accessibility unavailable. Nothing clicked."
            else try { service.confirm(proposal) }
                catch (_: Exception) { "Click request failed; outcome unverified." }
        reportProposal(answer)
    }
    override fun onDestroy() {
        shuttingDown = true
        clearProposal()
        activeFixture?.serviceStopped()
        activeFixture = null
        if (current === this) current = null
        capture?.requestStop(discardSpeech = true)
        capture = null
        transcript = ""
        if (handle != 0L) {
            Native.cancel(handle)
            Native.close(handle)
            handle = 0L
        }
        overlayRoot?.let { try { windows?.removeViewImmediate(it) } catch (_: RuntimeException) {} }
        overlayRoot = null
        proposalPanel = null
        chip = null
        if (receiverRegistered) {
            unregisterReceiver(screenOff)
            receiverRegistered = false
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        foreground = false
        super.onDestroy()
    }
    private inner class Capture(private val epoch: Long) : Runnable {
        private val lock = Any()
        @Volatile private var cancelled = false
        @Volatile private var discard = false
        @Volatile private var captureDone = false
        @Volatile private var asrFailed = false
        @Volatile private var asrReady = false
        private var finalText: String? = null
        private val initialized = CountDownLatch(1)
        // 4,000 samples = 250 ms. Capacity limits transient backlog to the 30-second session.
        private val queue = ArrayBlockingQueue<ShortArray>(120)
        private var record: AudioRecord? = null

        fun requestStop(discardSpeech: Boolean = false) {
            if (discardSpeech) discard = true
            cancelled = true
            synchronized(lock) {
                record?.let {
                    if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                        try { it.stop() } catch (_: IllegalStateException) {}
                }
            }
        }
        private fun publish(result: String) {
            main.post {
                if (capture !== this || handle == 0L || discard) return@post
                transcript = result
                update(lastLevel)
            }
        }
        private fun runAsr() {
            synchronized(LocalAsr.lock) {
                var desk = 0L
                var entered = false
                val out = ByteArray(128 * 1024)
                val assembler = Transcript()
                try {
                    if (cancelled) return
                    entered = Native.asrThreadEnter()
                    check(entered) { "Cannot initialize local ASR runtime" }
                    desk = LocalAsr.open(this@CaptureService)
                    if (cancelled) return
                    Native.asrBegin(desk)
                    asrReady = true
                    initialized.countDown()
                    while (!discard) {
                        val audio = queue.poll(100, TimeUnit.MILLISECONDS)
                        if (audio != null) {
                            try {
                                val count = Native.asrHear(desk, audio, audio.size, 1, out)
                                val result = assembler.update(out, count)
                                if (!discard) publish(result)
                            } finally {
                                audio.fill(0)
                                out.fill(0)
                            }
                        } else if (captureDone) {
                            val count = Native.asrHear(desk, ShortArray(0), 0, 2, out)
                            val result = assembler.update(out, count)
                            if (!discard) {
                                finalText = result
                                publish(result)
                            }
                            break
                        }
                    }
                } catch (e: Exception) {
                    asrFailed = !discard
                    requestStop()
                } catch (e: LinkageError) {
                    asrFailed = !discard
                    requestStop()
                } finally {
                    initialized.countDown()
                    try { if (desk != 0L) Native.asrClose(desk) }
                    finally { if (entered) Native.asrThreadLeave() }
                    out.fill(0)
                    // Discard any queued audio after failure, service shutdown, or flush.
                    while (true) { (queue.poll() ?: break).fill(0) }
                }
            }
        }

        override fun run() {
            var success = false
            var failure = false
            val pcm = ShortArray(512)
            val chunk = ShortArray(4000)
            var used = 0
            val asrThread = Thread(::runAsr, "actwire-asr")
            asrThread.start()
            try {
                while (!cancelled && !initialized.await(100, TimeUnit.MILLISECONDS)) { }
                if (cancelled) return
                check(asrReady) { "Local ASR unavailable" }
                val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                check(min > 0) { "No PCM capture buffer" }
                val active = synchronized(lock) {
                    if (cancelled) return
                    val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 2, 4096))
                    record = mic
                    check(mic.state == AudioRecord.STATE_INITIALIZED) { "Mic unavailable" }
                    mic.startRecording()
                    check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Mic did not start" }
                    mic
                }
                val started = SystemClock.elapsedRealtime()
                var last = 0L
                while (!cancelled && SystemClock.elapsedRealtime() - started < MAX_CAPTURE_MS) {
                    val read = active.read(pcm, 0, pcm.size, AudioRecord.READ_BLOCKING)
                    if (read < 0) {
                        if (cancelled) break
                        error("PCM read failed")
                    }
                    if (read == 0) continue
                    if (!success) {
                        success = true
                        main.post { if (capture === this && handle != 0L && Native.started(handle, epoch)) updatePhase() }
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (now - last >= 80L) {
                        last = now
                        val level = Native.peak(pcm, read)
                        main.post { if (capture === this && handle != 0L) update(level) }
                    }
                    var at = 0
                    while (at < read && !discard && !asrFailed) {
                        val n = minOf(chunk.size - used, read - at)
                        System.arraycopy(pcm, at, chunk, used, n)
                        at += n
                        used += n
                        if (used == chunk.size) {
                            val audio = chunk.copyOf()
                            if (!queue.offer(audio)) {
                                audio.fill(0)
                                error("Local ASR cannot keep up")
                            }
                            used = 0
                        }
                    }
                }
                if (used > 0 && !discard && !asrFailed) {
                    val audio = chunk.copyOf(used)
                    if (!queue.offer(audio)) {
                        audio.fill(0)
                        error("Local ASR cannot keep up")
                    }
                }
            } catch (e: Exception) {
                failure = !cancelled
            } catch (e: LinkageError) {
                failure = !cancelled
            } finally {
                synchronized(lock) {
                    record?.let {
                        try { if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) it.stop() }
                        catch (_: IllegalStateException) {}
                        it.release()
                    }
                    record = null
                }
                pcm.fill(0)
                chunk.fill(0)
                if (failure || !success) discard = true
                val hadCapture = success
                if (hadCapture) main.post {
                    if (capture === this && handle != 0L && Native.stopped(handle, epoch)) updatePhase()
                }
                captureDone = true
                // Never wait for model inference on the UI thread. A disabled service drops results.
                asrThread.join()
                while (true) { (queue.poll() ?: break).fill(0) }
                val failed = asrFailed || failure || (!success && !cancelled)
                main.post {
                    if (capture !== this || handle == 0L) return@post
                    capture = null
                    if (failed) {
                        transcript = ""
                        Native.fail(handle, epoch)
                    } else if (hadCapture) {
                        val complete = Native.complete(handle, epoch)
                        // Only the successful final flush after the microphone has stopped can propose.
                        if (complete && !discard) finalText?.let { maybePropose(it) }
                    } else Native.cancel(handle)
                    updatePhase()
                }
            }
        }
    }
}
