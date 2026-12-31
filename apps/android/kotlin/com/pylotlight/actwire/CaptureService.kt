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
import android.hardware.display.DisplayManager
import android.util.Log
import android.view.Display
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
        private const val MAX_CAPTURE_MS = 600_000L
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
    private var stage = ListenerStage.REQUEST

    internal fun isEnabled(): Boolean = foreground && handle != 0L && overlayRoot != null && !shuttingDown

    private fun at(value: ListenerStage) {
        stage = value
        ListenerStartup.stage(value)
    }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) stopSelf()
        }
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == DISABLE) {
            ListenerStartup.reset()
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
        if (isEnabled()) {
            ListenerStartup.enabled()
            if (fixture != null) toggleFixtureFromUi(fixture)
            return START_NOT_STICKY
        }
        if (shuttingDown || foreground) {
            ListenerStartup.failed(ListenerStage.REQUEST, "Stopping")
            stopSelf()
            return START_NOT_STICKY
        }
        at(ListenerStage.PERMISSIONS)
        if (!Settings.canDrawOverlays(this)) {
            startupFailed("FloatingControlPermissionOff")
            return START_NOT_STICKY
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            startupFailed("MicrophonePermissionOff")
            return START_NOT_STICKY
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            startupFailed("NotificationPermissionOff")
            return START_NOT_STICKY
        }
        try {
            // Meet Android's prompt foreground-service promotion requirement before
            // constructing the native engine or any UI.
            at(ListenerStage.NOTIFICATION)
            val manager = checkNotNull(getSystemService(NotificationManager::class.java))
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Actwire floating control", NotificationManager.IMPORTANCE_LOW))
            val n = notification(Native.IDLE)
            at(ListenerStage.FOREGROUND)
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(NOTIFICATION, n)
            foreground = true

            at(ListenerStage.NATIVE)
            Native.ensureLoaded()
            handle = Native.open()
            check(handle != 0L) { "Blood listener unavailable" }
            at(ListenerStage.RECEIVER)
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, filter, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(screenOff, filter)
            receiverRegistered = true
            showChip()
            current = this
            CommandTestActivity.current?.let { showFixture(it) }
            if (!shuttingDown) {
                update(0)
                ListenerStartup.enabled()
                if (fixtureToggle && activeFixture === fixture) toggle()
            }
        } catch (e: RuntimeException) {
            startupFailed(e)
        } catch (e: LinkageError) {
            startupFailed(e)
        }
        return START_NOT_STICKY
    }
    private fun startupFailed(reason: String) {
        shuttingDown = true
        ListenerStartup.failed(stage, reason)
        Log.e("ActwireListener", "${stage.name}: $reason")
        Toast.makeText(this, ListenerStartup.status.line(), Toast.LENGTH_LONG).show()
        stopSelf()
    }
    private fun startupFailed(error: Throwable) {
        shuttingDown = true
        ListenerStartup.failed(stage, error)
        Log.e("ActwireListener", "${stage.name}: ${ListenerStartup.status.reason}")
        Toast.makeText(this, ListenerStartup.status.line(), Toast.LENGTH_LONG).show()
        stopSelf()
    }
    private fun showChip() {
        // A Service is not a visual/display Context. Android requires an associated
        // Display before creating a window Context for TYPE_APPLICATION_OVERLAY.
        at(ListenerStage.DISPLAY)
        val displayManager = checkNotNull(getSystemService(DisplayManager::class.java))
        val display = checkNotNull(displayManager.getDisplay(Display.DEFAULT_DISPLAY))
        val displayContext = createDisplayContext(display)
        at(ListenerStage.WINDOW_CONTEXT)
        val context = if (Build.VERSION.SDK_INT >= 30)
            displayContext.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            else displayContext
        val manager = checkNotNull(context.getSystemService(WindowManager::class.java))
        windows = manager
        at(ListenerStage.HUD)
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
        at(ListenerStage.ATTACH)
        manager.addView(root, params)
    }
    private fun fixtureOverlayHidden(hidden: Boolean) {
        overlayRoot?.let { root ->
            val params = root.layoutParams as? WindowManager.LayoutParams ?: return@let
            if (hidden) params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            else params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            root.visibility = if (hidden) View.GONE else View.VISIBLE
            try { windows?.updateViewLayout(root, params) }
            catch (e: RuntimeException) {
                stage = ListenerStage.FIXTURE
                startupFailed(e)
            }
        }
    }
    internal fun toggleFixtureFromUi(activity: CommandTestActivity): Boolean {
        if (!isEnabled() || CommandTestActivity.current !== activity) return false
        if (activeFixture !== activity) showFixture(activity)
        if (!shuttingDown) toggle()
        return true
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
            Native.LISTENING -> "Listening (max. 10 minutes) — stop any time"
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
        capture?.let { it.requestStop(discardSpeech = true); return }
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
    /** Called only for a complete neural VAD endpoint on the main thread.
     * Return true to keep listening; a pending confirmation stops capture first. */
    private fun dispatchFinal(finalText: String): Boolean {
        if (shuttingDown || handle == 0L) return false
        val command = VoiceCommand.parse(finalText)
        if (command == VoiceCommand.Stop) {
            reportProposal("Listening stopped.")
            return false
        }
        if (command == VoiceCommand.Unknown) {
            reportProposal("Try click <label>, type <words>, say <words>, go back, or stop listening.")
            return true
        }
        val service = ActwireAccessibilityService.current
        val setupState = AccessibilitySetup.state(this)
        if (service == null || setupState != AccessibilitySetup.State.CONNECTED) {
            showVoiceSetup(setupState)
            return false
        }
        return try {
            when (command) {
                is VoiceCommand.Type -> { reportProposal(service.type(command.payload)); true }
                VoiceCommand.Back -> { reportProposal(service.goBack()); false }
                is VoiceCommand.Click -> {
                    val result = service.propose(command.text)
                    val proposal = result.proposal
                    if (proposal == null) { reportProposal(result.message); true }
                    else if (proposal.snapshot.fixtureToken != 0L) {
                        // Same exact fresh resolver as explicit confirmation.
                        reportProposal(service.confirm(proposal)); true
                    } else {
                        clearProposal()
                        pending = proposal
                        proposalPanel?.proposal(proposal)
                        activeFixture?.showProposal(proposal)
                        val task = Runnable {
                            if (pending === proposal) reportProposal("Proposal expired. Nothing clicked.")
                        }
                        expiry = task
                        main.postDelayed(task, (proposal.expiresAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                        false
                    }
                }
                else -> true
            }
        } catch (_: Exception) { reportProposal("No eligible action; outcome unverified."); false }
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
        ListenerStartup.stopped()
        super.onDestroy()
    }
    private inner class Capture(private val epoch: Long) : Runnable {
        private val lock = Any()
        @Volatile private var cancelled = false
        @Volatile private var discard = false
        @Volatile private var captureDone = false
        @Volatile private var asrFailed = false
        @Volatile private var asrReady = false
        private val initialized = CountDownLatch(1)
        // Limit inference backlog to about 2 seconds; fail rather than replay stale audio.
        private val queue = ArrayBlockingQueue<ShortArray>(64)
        private val gate = UtteranceGate()
        private var record: AudioRecord? = null

        fun requestStop(discardSpeech: Boolean = true) {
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
                if (capture !== this || handle == 0L || discard || cancelled) return@post
                transcript = result
                update(lastLevel)
            }
        }
        private fun runAsr() {
            synchronized(LocalAsr.lock) {
                var desk = 0L
                var vad = 0L
                var entered = false
                val out = ByteArray(128 * 1024)
                var assembler = Transcript()
                val endpoint = Endpoint()
                val pre = java.util.ArrayDeque<ShortArray>()
                val chunk = ShortArray(512 * 8)
                var used = 0
                var speechId = 0L
                fun clearPre() { while (pre.isNotEmpty()) pre.removeFirst().fill(0) }
                fun resetSpeech() {
                    assembler = Transcript()
                    chunk.fill(0); used = 0
                    check(Native.asrBegin(desk)) { "Cannot reset ASR" }
                }
                try {
                    if (cancelled) return
                    entered = Native.asrThreadEnter()
                    check(entered) { "Cannot initialize local ASR runtime" }
                    desk = LocalAsr.open(this@CaptureService)
                    if (cancelled) return
                    vad = Native.vadOpen(desk)
                    check(vad != 0L) { "Cannot initialize neural VAD" }
                    check(Native.asrBegin(desk)) { "Cannot initialize local ASR" }
                    asrReady = true
                    initialized.countDown()
                    while (!discard && !cancelled) {
                        val audio = queue.poll(100, TimeUnit.MILLISECONDS)
                        if (audio == null) {
                            if (captureDone) break
                            continue
                        }
                        try {
                            val event = endpoint.frame(Native.vadProbability(vad, audio))
                            if (event == Endpoint.Event.IDLE || event == Endpoint.Event.START) {
                                pre.addLast(audio.copyOf())
                                if (pre.size > 8) pre.removeFirst().fill(0)
                                if (event == Endpoint.Event.IDLE) continue
                                while (pre.isNotEmpty()) {
                                    val f = pre.removeFirst()
                                    f.copyInto(chunk, used); used += f.size; f.fill(0)
                                }
                                publish("Hearing speech…")
                            } else if (event == Endpoint.Event.TOO_LONG) {
                                resetSpeech()
                                publish("Phrase too long. Pause and try a short command.")
                                continue
                            } else if (event == Endpoint.Event.DRAIN) continue
                            else { audio.copyInto(chunk, used); used += audio.size }
                            val ending = event == Endpoint.Event.END
                            if (!ending && used < chunk.size) continue
                            val count = Native.asrHear(desk, chunk, used, if (ending) 2 else 1, out)
                            assembler.update(out, count)
                            chunk.fill(0); used = 0; out.fill(0)
                            if (!ending) {
                                publish(assembler.text(false))
                                continue
                            }
                            // Only committed words after a successful final call can dispatch.
                            val result = assembler.text(true)
                            val id = ++speechId
                            val consumed = CountDownLatch(1)
                            main.post {
                                try {
                                    if (capture === this && handle != 0L && !discard && !cancelled && gate.accept(id)) {
                                        transcript = result
                                        update(lastLevel)
                                        if (result.isNotBlank() && !dispatchFinal(result)) requestStop()
                                    }
                                } finally { consumed.countDown() }
                            }
                            while (!cancelled && !consumed.await(100, TimeUnit.MILLISECONDS)) { }
                            if (cancelled) break
                            // A slow action cannot replay buffered speech after the screen changes.
                            check(queue.size <= 32) { "Speech decision took too long" }
                            resetSpeech(); endpoint.reset()
                            check(Native.vadReset(vad)) { "Cannot reset neural VAD" }
                        } finally { audio.fill(0); out.fill(0) }
                    }
                } catch (e: Exception) {
                    asrFailed = !discard
                    requestStop()
                } catch (e: LinkageError) {
                    asrFailed = !discard
                    requestStop()
                } finally {
                    initialized.countDown()
                    try { if (vad != 0L) Native.vadClose(vad) }
                    finally {
                        try { if (desk != 0L) Native.asrClose(desk) }
                        finally { if (entered) Native.asrThreadLeave() }
                    }
                    clearPre(); chunk.fill(0); out.fill(0)
                    while (true) { (queue.poll() ?: break).fill(0) }
                }
            }
        }

        override fun run() {
            var success = false
            var failure = false
            val pcm = ShortArray(512)
            val chunk = ShortArray(512)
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
                // Manual stop and time limits discard any incomplete utterance.
                discard = true
                cancelled = true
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
                discard = true
                cancelled = true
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
                        Native.complete(handle, epoch)
                    } else Native.cancel(handle)
                    updatePhase()
                }
            }
        }
    }
}
