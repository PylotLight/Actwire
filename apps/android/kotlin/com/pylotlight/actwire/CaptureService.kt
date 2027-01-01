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
    private val media by lazy { MediaAttenuation(this, main) }
    private var handle = 0L
    private var windows: WindowManager? = null
    private var chip: StatusChip? = null
    private var overlayRoot: LinearLayout? = null
    private var edgeGlow: EdgeGlowOverlay? = null
    private var proposalPanel: ProposalPanel? = null
    private var pending: ClickProposal? = null
    private var pendingVisual: OcrSelection? = null
    private data class PendingWorkflow(val plan: WorkflowPlan, val expiresAt: Long)
    private var pendingWorkflow: PendingWorkflow? = null
    private var ocrRequest: OcrRequest? = null
    private var visualMarker: View? = null
    private var visualWatcher: Runnable? = null
    private data class Options(
        val title: String, val labels: List<String>, val current: () -> Boolean,
        val select: (Int, () -> Unit) -> Boolean, val bounds: List<ControlBounds?> = emptyList(),
        val telegramWindow: Int? = null
    )
    private var options: Options? = null
    private var hintExpires = 0L
    private var hintPage = 0
    private var sequenceCancel: (() -> Unit)? = null
    private var recentNavigation: NavigationUndo? = null
    private val undoExpiry = Runnable { recentNavigation = null }
    private fun clearUndo() {
        recentNavigation = null
        main.removeCallbacks(undoExpiry)
        ActwireAccessibilityService.current?.clearUndo()
    }
    private var expiry: Runnable? = null
    private var hideResult: Runnable? = null
    private var capture: Capture? = null
    private var foreground = false
    private var armed = false
    private var screenSuspended = false
    private var receiverRegistered = false
    private var shuttingDown = false
    private var transcript = ""
    private var lastLevel = 0
    private var hudPresentation: FloatingHudPresentation? = null
    private var activeFixture: CommandTestActivity? = null
    private var stage = ListenerStage.REQUEST

    internal fun isEnabled(): Boolean = foreground && handle != 0L && armed && !shuttingDown
    internal fun isSuspended(): Boolean = isEnabled() && screenSuspended

    internal var displayPhase = Native.IDLE
        private set

    internal fun toggleFromHome() {
        if (isEnabled() && activeFixture == null && displayPhase != Native.PROCESSING) toggle()
    }

    private fun cue(event: CueEvent) {
        if (screenSuspended || !screenAccessible() || shuttingDown) return
        val active=capture
        if(active!=null) active.decisionCue(event)
        else CueAudio.play(this,event)
    }

    private fun screenAccessible(): Boolean =
        getSystemService(android.os.PowerManager::class.java)?.isInteractive == true &&
            getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == false

    private fun suspendForScreen() {
        if (!armed || screenSuspended || shuttingDown) return
        screenSuspended = true
        hudPresentation?.stopMotion()
        CueAudio.stopPlayback()
        Diagnostics.record(this, "Screen locked/off • listener armed, microphone stopped")
        capture?.requestStop(discardSpeech = true)
        sequenceCancel?.invoke()
        media.end()
        clearUndo()
        clearProposal()
        transcript = ""
        if (handle != 0L) Native.cancel(handle)
        fixtureOverlayHidden(true)
        updatePhase()
        ListenerStartup.enabled()
    }

    private fun resumeAfterUnlock() {
        if (!armed || !screenSuspended || shuttingDown || !screenAccessible()) return
        if (!Settings.canDrawOverlays(this) || !RequiredPermissions.ready(this)) {
            stage = ListenerStage.PERMISSIONS
            startupFailed("PermissionRevoked")
            return
        }
        try {
            // If the platform detached the windows while sleeping, recreate the
            // idle indicator; never begin PCM or carry a pending action.
            if (overlayRoot?.isAttachedToWindow != true || edgeGlow?.isAttachedToWindow != true) {
                disposeOverlay()
                showChip()
            }
            screenSuspended = false
            transcript = ""
            fixtureOverlayHidden(activeFixture != null)
            updatePhase()
            ListenerStartup.enabled()
            Diagnostics.record(this, "Screen unlocked • idle ruby restored, microphone off")
        } catch (e: RuntimeException) { startupFailed(e) }
        catch (e: LinkageError) { startupFailed(e) }
    }

    private fun at(value: ListenerStage) {
        stage = value
        ListenerStartup.stage(value)
    }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val accessible = when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> false
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> screenAccessible()
                else -> return
            }
            when (ArmedScreenPolicy.transition(armed && !shuttingDown, screenSuspended, accessible)) {
                ArmedScreenPolicy.Transition.SUSPEND -> suspendForScreen()
                ArmedScreenPolicy.Transition.RESTORE_IDLE -> resumeAfterUnlock()
                ArmedScreenPolicy.Transition.NONE -> Unit
            }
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
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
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
            startForeground(NOTIFICATION, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            foreground = true

            at(ListenerStage.NATIVE)
            Native.ensureLoaded()
            handle = Native.open()
            check(handle != 0L) { "Blood listener unavailable" }
            at(ListenerStage.RECEIVER)
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            registerReceiver(screenOff, filter, Context.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
            showChip()
            CueAudio.prepare(this)
            armed = true
            current = this
            CommandTestActivity.current?.let { showFixture(it) }
            if (!screenAccessible()) suspendForScreen()
            if (!shuttingDown) {
                update(0)
                ListenerStartup.enabled()
                cue(CueEvent.ARM)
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
        cue(CueEvent.ERROR)
        Diagnostics.record(this, "Startup failed • ${stage.name} • $reason")
        shuttingDown = true
        ListenerStartup.failed(stage, reason)
        Log.e("ActwireListener", "${stage.name}: $reason")
        Toast.makeText(this, ListenerStartup.status.line(), Toast.LENGTH_LONG).show()
        stopSelf()
    }
    private fun startupFailed(error: Throwable) {
        cue(CueEvent.ERROR)
        Diagnostics.record(this, "Startup failed • ${stage.name} • ${Diagnostics.failure(error)}")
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
        val context = displayContext.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val manager = checkNotNull(context.getSystemService(WindowManager::class.java))
        windows = manager
        at(ListenerStage.HUD)
        val glow = EdgeGlowOverlay(context)
        edgeGlow = glow
        val glowParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "Actwire edge lighting"
            alpha = .75f
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        val view = StatusChip(context, ::toggle, ::openSettingsFromHud)
        view.onGrab = { hudPresentation?.stopMotion(save = true) }
        view.onDrag = { dx,dy,finished -> hudPresentation?.drag(dx,dy,finished) }
        view.onFling = { vx,vy -> hudPresentation?.launchFling(vx,vy) }
        chip = view
        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        overlayRoot = root
        val panel = ProposalPanel(context, ::confirmProposal, ::cancelProposal, ::openVoiceSetup) { hudPresentation?.relayout() }
        proposalPanel = panel
        root.addView(panel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(context, 8) })
        root.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, HudLayout.HEIGHT)))
        hudPresentation = FloatingHudPresentation(root, view, panel, manager, main) { error ->
            if (!shuttingDown) { stage = ListenerStage.HUD; startupFailed(error) }
        }
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) { root.post { hudPresentation?.relayout() } }
            override fun onViewDetachedFromWindow(view: View) {
                // A visible stop control is mandatory while recording.
                if (!shuttingDown && !screenSuspended && screenAccessible()) stopSelf()
            }
        })
        val params = WindowManager.LayoutParams(
            dp(context, HudLayout.IDLE_WIDTH), WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(context, 16)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            title = "Actwire microphone control"
            setFitInsetsTypes(0)
        }
        at(ListenerStage.ATTACH)
        manager.addView(glow, glowParams)
        manager.addView(root, params)
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        edgeGlow?.refreshLayout()
        hudPresentation?.relayout()
    }
    private fun fixtureOverlayHidden(requestedHidden: Boolean) {
        val hidden = requestedHidden || screenSuspended
        edgeGlow?.let { glow ->
            if (hidden) glow.visibility = View.GONE
            else if (handle != 0L) glow.update(Native.phase(handle), lastLevel)
        }
        overlayRoot?.let { root ->
            val params = root.layoutParams as? WindowManager.LayoutParams ?: return@let
            if (hidden) params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            else params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            root.visibility = if (hidden) View.GONE else View.VISIBLE
            try { if (root.isAttachedToWindow) windows?.updateViewLayout(root, params) }
            catch (e: RuntimeException) {
                if (screenSuspended) return@let
                stage = ListenerStage.FIXTURE
                startupFailed(e)
            }
        }
    }
    internal fun toggleFixtureFromUi(activity: CommandTestActivity): Boolean {
        if (!isEnabled() || screenSuspended || !screenAccessible() || CommandTestActivity.current !== activity) return false
        if (activeFixture !== activity) showFixture(activity)
        if (!shuttingDown) toggle()
        return true
    }
    internal fun showFixture(activity: CommandTestActivity) {
        if (CommandTestActivity.current !== activity || !foreground || shuttingDown) return
        if (activeFixture !== activity) {
            // Never carry a pending capture or action from a different foreground screen into the test.
            capture?.requestStop(discardSpeech = true)
            sequenceCancel?.invoke()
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
        sequenceCancel?.invoke()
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
        val detail = if (screenSuspended) "Armed; ruby hidden and microphone off until unlocked" else when (phase) {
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
        if (displayPhase != phase) {
            displayPhase = phase
            ListenerStartup.phaseChanged()
        }
        if (!screenSuspended) {
            hudPresentation?.update(phase, level, transcript)
            if (activeFixture == null) edgeGlow?.update(phase, level)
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
        val tap = System.nanoTime()
        if (shuttingDown || handle == 0L || screenSuspended || !screenAccessible()) return
        capture?.let {
            Diagnostics.record(this, "Stop requested by tap")
            it.requestStop(discardSpeech = true); sequenceCancel?.invoke(); return
        }
        // Tapping the listening chip while a proposal is pending never confirms it.
        if (pending != null || pendingVisual != null || pendingWorkflow != null || ocrRequest != null) { cancelProposal(); return }
        clearProposal()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return
        }
        startCapture(SystemClock.elapsedRealtime() + MAX_CAPTURE_MS, 0, tap)
    }
    private fun startCapture(deadline: Long, attempt: Int, tap: Long) {
        if (screenSuspended || !screenAccessible()) { media.end(); CueAudio.release(this@CaptureService); return }
        val epoch = Native.request(handle)
        if (epoch == 0L) { media.end(); CueAudio.release(this@CaptureService); return }
        if (attempt == 0) media.begin()
        val cueDelay=if(attempt==0) CueAudio.reserve(this) else 0L
        val session = Capture(epoch, deadline, attempt, tap)
        Diagnostics.record(this, "Capture $epoch • " + if (attempt == 0) "starting" else "retry $attempt of 2")
        transcript = if (attempt == 0) "" else "Restarting listener…"
        capture = session
        updatePhase()
        val delay=if(attempt==0) cueDelay else attempt*600L
        if(delay==0L) session.launch()
        else main.postDelayed({
            if (capture !== session || shuttingDown || handle == 0L) return@postDelayed
            if (!session.isRunning() || SystemClock.elapsedRealtime() >= deadline ||
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
                screenSuspended || !screenAccessible()) {
                Diagnostics.record(this, "Capture $epoch • start cancelled")
                media.end()
                capture = null
                CueAudio.stopPlayback()
                CueAudio.release(this@CaptureService)
                transcript = ""
                Native.cancel(handle)
                updatePhase()
                cue(CueEvent.LISTEN_STOP)
            } else session.launch()
        }, delay)
    }
    internal fun telegramScrolled(windowId: Int) {
        if (options?.telegramWindow == windowId) {
            clearProposal()
            Diagnostics.record(this, "Telegram choices cleared after scroll")
        }
    }

    private fun clearProposal() {
        expiry?.let { main.removeCallbacks(it) }
        hideResult?.let { main.removeCallbacks(it) }
        expiry = null
        hideResult = null
        pending = null
        pendingVisual = null
        pendingWorkflow = null
        ocrRequest?.cancel()
        ocrRequest = null
        visualWatcher?.let { main.removeCallbacks(it) }; visualWatcher=null
        clearVisualMarker()
        options = null
        hintExpires = 0L
        hintPage = 0
        proposalPanel?.clear()
        edgeGlow?.clearBadges()
        activeFixture?.clearProposal()
    }
    private fun reportProposal(message: String, duration: Long = 6_000L, event: CueEvent? = CuePolicy.outcome(message)) {
        Diagnostics.outcome(message)?.let { Diagnostics.record(this, it) }
        event?.let(::cue)
        clearProposal()
        proposalPanel?.result(message)
        activeFixture?.showResult(message)
        val task = Runnable { clearProposal() }
        hideResult = task
        main.postDelayed(task, duration)
    }
    private fun offer(proposal: ClickProposal) {
        Diagnostics.record(this, "Awaiting physical confirmation • ${proposal.choice.status}")
        cue(CueEvent.CHOICE)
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

    private fun offerWorkflow(plan: WorkflowPlan) {
        Diagnostics.record(this, "Awaiting plan confirmation • ${plan.steps.size} step(s)")
        cue(CueEvent.CHOICE)
        clearProposal()
        val proposal = PendingWorkflow(plan, SystemClock.elapsedRealtime() + 15_000L)
        pendingWorkflow = proposal
        proposalPanel?.workflowProposal(plan)
        activeFixture?.showResult("Review plan: ${plan.summary}\nConfirm from the floating ruby or cancel.")
        val task = Runnable {
            if (pendingWorkflow === proposal) reportProposal("Plan expired. Nothing started.")
        }
        expiry = task
        main.postDelayed(task, 15_000L)
    }

    /** Execute a bounded 1–3 step safe workflow one step at a time.
     * Foreground steps wait up to 2.4 s for the foreground package to change/match
     * before advancing; any failure, disconnect, lock, or Stop aborts cleanly. */
    private fun startWorkflow(plan: WorkflowPlan, service: ActwireAccessibilityService, done: () -> Unit): Boolean {
        val timing = CommandTiming.current
        val activeSession = capture
        if (sequenceCancel != null) return false
        activeSession?.executingSequence = true
        val cursor = WorkflowCursor(plan)
        var finished = false
        var lastOpenedPackage: String? = null
        fun live(): Boolean = !shuttingDown && !screenSuspended && screenAccessible() &&
            (activeSession == null || (capture === activeSession && activeSession.isRunning())) &&
            ActwireAccessibilityService.current === service &&
            AccessibilitySetup.state(this) == AccessibilitySetup.State.CONNECTED
        fun finish(message: String, event: CueEvent? = CuePolicy.outcome(message)) {
            if (finished) return
            finished = true
            cursor.cancel()
            sequenceCancel = null
            if (!shuttingDown && message.isNotEmpty()) reportProposal(message, event = event)
            done()
        }
        sequenceCancel = { finish("Plan cancelled (${cursor.completed}/${plan.steps.size}).", CueEvent.CANCEL) }
        fun stepShowControls(): String? {
            val discovery = service.discoverWithBounds()
            return if (discovery == null) "No eligible controls to show."
            else {
                val items = if (TelegramLabels.supported(discovery.snapshot.packageName))
                    discovery.snapshot.controls.sortedWith(compareBy<Control> { discovery.bounds[it.id]?.top ?: Int.MAX_VALUE }
                        .thenBy { discovery.bounds[it.id]?.left ?: Int.MAX_VALUE })
                else discovery.snapshot.controls
                showHintPage(controls(service, discovery.snapshot, items, explicitNavigation = true, bounds = discovery.bounds))
                null
            }
        }
        fun advanceWithOutcome(step: WorkflowStep, stepNum: Int, expectedPkg: String?, outcome: String,
                               receipt: WorkflowReceipt, nextStep: () -> Unit) {
            if (finished) return
            if (!live()) { finish("Plan stopped (${cursor.completed}/${plan.steps.size}); listener changed."); return }
            Diagnostics.record(this, "Workflow step $stepNum/${plan.steps.size} • ${step.kind.name} • ${receipt.name}")
            if (receipt == WorkflowReceipt.REJECTED) {
                finish("Plan stopped ($stepNum/${plan.steps.size}): $outcome"); return
            }
            val terminal = cursor.completed + 1 >= plan.steps.size
            fun settled() {
                if (finished || !live()) { finish("Plan stopped; listener changed."); return }
                cursor.advance()
                if (terminal) finish(if (plan.steps.size == 1) outcome else "$outcome (${cursor.completed}/${plan.steps.size} steps)")
                else main.postDelayed({
                    if (expectedPkg != null && service.foregroundPackage() != expectedPkg)
                        finish("Plan stopped; foreground changed. Say the remaining command again.")
                    else CommandTiming.during(timing) { nextStep() }
                }, 100L)
            }
            // Opening a maps app is not proof that a search or route was applied.
            if (!terminal && step.kind in setOf(WorkflowKind.MAPS, WorkflowKind.NAVIGATE, WorkflowKind.PLAY_QUERY)) {
                finish("Step $stepNum requested; outcome unknown. Plan paused. Say the remaining command again.")
                return
            }
            // A known destination package can be observed even on the final step.
            // A different arbitrary foreground app is never a receipt.
            if (expectedPkg != null) {
                cursor.expectForeground(expectedPkg)
                val deadline = SystemClock.elapsedRealtime() + 2_400L
                fun awaitForeground() {
                    if (finished) return
                    if (!live()) { finish("Plan stopped; listener changed."); return }
                    if (cursor.matchesForeground(service.foregroundPackage())) {
                        timing?.verified()
                        settled()
                    } else if (SystemClock.elapsedRealtime() >= deadline) {
                        finish("Plan stopped ($stepNum/${plan.steps.size}); expected app not observed. Request may have succeeded.")
                    } else main.postDelayed({ awaitForeground() }, 100L)
                }
                reportProposal("Step $stepNum/${plan.steps.size}: ${step.label()}…")
                main.postDelayed({ awaitForeground() }, 100L)
            } else if (receipt == WorkflowReceipt.OBSERVED || terminal) {
                settled()
            } else {
                finish("Step $stepNum requested; outcome unknown. Plan paused. Say the remaining command again.")
            }
        }
        fun isMapsPkg(pkg: String?): Boolean {
            val p = pkg?.lowercase(java.util.Locale.ROOT).orEmpty()
            return p.contains("map") || p.contains("waze") || p.contains("osmand")
        }
        fun advance() {
            if (finished) return
            if (!live()) { finish("Plan stopped (${cursor.completed}/${plan.steps.size}); screen or listener changed."); return }
            val step = cursor.current()
            if (step == null) { finish("Plan complete: ${cursor.completed}/${plan.steps.size} steps requested.", CueEvent.ACKNOWLEDGE); return }
            val stepNum = cursor.completed + 1
            var expectedPkg: String? = null
            val outcome = try {
                when (step.kind) {
                    WorkflowKind.OPEN -> {
                        val appRank = service.appMatches(step.arg)
                        val app = appRank.direct?.takeIf { NavigationPolicy.strongMatch(step.arg, it.first) }
                        if (app == null) {
                            finish("Plan stopped ($stepNum/${plan.steps.size}); app “${step.arg}” not uniquely matched."); return
                        }
                        expectedPkg = app.second.packageName
                        lastOpenedPackage = expectedPkg
                        service.openApp(app)
                    }
                    WorkflowKind.MAPS -> {
                        val preferred = lastOpenedPackage?.takeIf { isMapsPkg(it) }
                        expectedPkg = preferred
                        service.searchMaps(step.arg, preferredPackage = preferred)
                    }
                    WorkflowKind.NAVIGATE -> {
                        val preferred = lastOpenedPackage?.takeIf { isMapsPkg(it) }
                        expectedPkg = preferred
                        service.navigateMaps(step.arg, preferredPackage = preferred)
                    }
                    WorkflowKind.HOME -> {
                        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        expectedPkg = home.resolveActivity(packageManager)?.packageName?.takeUnless { it == "android" }
                        service.goHome()
                    }
                    WorkflowKind.BACK -> service.goBack()
                    WorkflowKind.SCROLL_DOWN -> service.scroll(true)
                    WorkflowKind.SCROLL_UP -> service.scroll(false)
                    WorkflowKind.TAP -> service.clickControlByName(step.arg)
                    WorkflowKind.PLAY_QUERY -> {
                        media.end()
                        MediaCommands.playQuery(this, step.arg, lastOpenedPackage)
                    }
                    WorkflowKind.MEDIA -> {
                        val cmd = step.mediaCommand()
                        if (cmd == null) { finish("Plan stopped ($stepNum/${plan.steps.size}); invalid media action."); return }
                        if (cmd == MediaCommand.PLAY || cmd == MediaCommand.TOGGLE) media.end()
                        MediaCommands.dispatchVerified(this, cmd) { mediaResult ->
                            CommandTiming.during(timing) {
                                advanceWithOutcome(step, stepNum, expectedPkg, mediaResult.message, WorkflowReceipts.fromMedia(mediaResult)) { advance() }
                            }
                        }
                        return
                    }
                    WorkflowKind.SHOW -> {
                        val err = stepShowControls()
                        if (err != null) finish(err)
                        else { cursor.advance(); finish("") }
                        return
                    }
                }
            } catch (_: Exception) {
                finish("Plan stopped ($stepNum/${plan.steps.size}); step failed.")
                return
            }
            advanceWithOutcome(step, stepNum, expectedPkg, outcome, WorkflowReceipts.fromNative(step.kind, outcome)) { advance() }
        }
        Diagnostics.record(this, "Workflow started • ${plan.steps.size} step(s)")
        main.post { CommandTiming.during(timing) { advance() } }
        return true
    }

    /** A whole, exact local plan is validated before its first action. Every
     * step re-resolves the same fixture and waits for its real receipt. */
    private fun startSequence(steps: List<String>, service: ActwireAccessibilityService, done: () -> Unit): Boolean {
        val timing = CommandTiming.current
        val session = capture ?: return false
        val fixture = activeFixture ?: return false
        val token = fixture.token
        if (token == 0L || CommandTestActivity.current !== fixture || sequenceCancel != null) return false
        val preflight = steps.map { service.propose(it, allowSuggestion = false).proposal ?: return false }
        val snapshot = preflight.first().snapshot
        if (snapshot.fixtureToken != token || preflight.any {
            !it.choice.isExact || it.snapshot != snapshot || FixtureControls.label(it.control.viewId) != it.control.label
        }) return false
        session.executingSequence = true
        val receipts = SequenceReceipts(preflight.map { it.control.label })
        var finished = false
        fun live(): Boolean = !shuttingDown && session.isRunning() && capture === session &&
            activeFixture === fixture && CommandTestActivity.current === fixture && fixture.token == token &&
            ActwireAccessibilityService.current === service &&
            AccessibilitySetup.state(this) == AccessibilitySetup.State.CONNECTED
        fun finish(message: String) {
            if (finished) return
            finished = true
            receipts.cancel()
            sequenceCancel = null
            if (!shuttingDown) reportProposal(message)
            done()
        }
        sequenceCancel = { finish("Sequence cancelled (${receipts.completed}/${steps.size}).") }
        fun safely(action: () -> Unit) {
            if (finished) return
            try { CommandTiming.during(timing, action) }
            catch (_: Exception) { finish("Sequence stopped (${receipts.completed}/${steps.size}); outcome unverified.") }
        }
        fun advance() {
            if (finished) return
            if (!live()) { finish("Sequence stopped (${receipts.completed}/${steps.size}); screen or listener changed."); return }
            if (receipts.completed == steps.size) { finish("Sequence complete: ${receipts.completed}/${steps.size} receipts."); return }
            val next = preflight[receipts.completed]
            val fresh = service.propose(steps[receipts.completed], allowSuggestion = false).proposal
            if (fresh == null || !fresh.choice.isExact || fresh.snapshot != snapshot || fresh.control != next.control) {
                finish("Sequence stopped (${receipts.completed}/${steps.size}); target changed."); return
            }
            if (!receipts.expect(fixture.receiptState(), fresh.control.label) || service.confirm(fresh) != "Android accepted the click request.") {
                finish("Sequence stopped (${receipts.completed}/${steps.size}); click not accepted."); return
            }
            val deadline = SystemClock.elapsedRealtime() + 800L
            fun receipt() {
                if (finished) return
                if (!live()) { finish("Sequence stopped (${receipts.completed}/${steps.size}); listener changed."); return }
                val actual = fixture.receiptState()
                when (receipts.observe(actual)) {
                    SequenceReceipts.Observation.ADVANCED -> {
                        timing?.verified()
                        reportProposal("Sequence ${receipts.completed}/${steps.size}: ${actual.last}")
                        main.postDelayed({ safely { advance() } }, 160L)
                    }
                    SequenceReceipts.Observation.REJECT -> finish("Sequence stopped (${receipts.completed}/${steps.size}); receipt changed.")
                    SequenceReceipts.Observation.WAIT -> {
                        if (SystemClock.elapsedRealtime() >= deadline)
                            finish("Sequence stopped (${receipts.completed}/${steps.size}); receipt not verified.")
                        else main.postDelayed({ safely { receipt() } }, 40L)
                    }
                }
            }
            main.postDelayed({ safely { receipt() } }, 80L)
        }
        reportProposal("Running ${steps.size} local actions. Tap Stop to cancel.")
        main.post { safely { advance() } }
        return true
    }

    /** Explicit OS actions may change the window. Discard buffered speech
     * during the short settle interval and then resume the existing listener.
     * The Stop button still cancels; never replay a phrase on a new screen. */
    private fun runRoute(done: () -> Unit, afterSettle: (() -> Unit)? = null, action: () -> String): Boolean {
        val timing = CommandTiming.current
        val session = capture ?: return false
        session.executingSequence = true
        var finished = false
        fun finish() {
            if (finished) return
            finished = true
            sequenceCancel = null
            done()
        }
        sequenceCancel = { finish() }
        try { reportProposal(action()) }
        catch (_: Exception) { reportProposal("Android action unavailable; outcome unverified.") }
        main.postDelayed({
            if (!finished && capture === session && session.isRunning() && !shuttingDown) {
                try { CommandTiming.during(timing) { afterSettle?.invoke() } } catch (_: Exception) { reportProposal("Outcome not verified.") }
            }
            finish()
        }, 450L)
        return true
    }

    private fun chooseProposal(service: ActwireAccessibilityService, proposal: ClickProposal, done: () -> Unit,
                               explicitNavigation: Boolean): Boolean {
        if (proposal.snapshot.fixtureToken != 0L && proposal.choice.isExact) {
            reportProposal(service.confirm(proposal)); return true
        }
        if (explicitNavigation && proposal.choice.status != "context" && !proposal.choice.isSuggestion && NavigationPolicy.canDirect(proposal.snapshot, proposal.control, proposal.choice.status == "number")) {
            Diagnostics.record(this, "Direct eligible click • ${proposal.control.navigation.name}")
            var accepted = false
            return runRoute(done, afterSettle = {
                // Only roles with positive navigation evidence are eligible for a
                // verified Back receipt. Ordinary generic clicks never imply undo.
                if (accepted && proposal.control.navigation in setOf(NavigationKind.TAB, NavigationKind.CHAT_ROW)) {
                    val destination = service.discover()
                    if (destination != null && destination.packageName == proposal.snapshot.packageName && destination != proposal.snapshot) {
                        recentNavigation = NavigationUndo(proposal.snapshot, destination, SystemClock.elapsedRealtime() + 30_000L)
                        main.removeCallbacks(undoExpiry)
                        main.postDelayed(undoExpiry, 30_000L)
                    }
                }
            }) {
                val session = capture
                val answer = service.directNavigation(proposal, ::safeTapPoint) { feedback ->
                    if (session != null && capture === session && session.isRunning() && !screenSuspended && screenAccessible())
                        reportProposal(feedback)
                }
                accepted = answer == "Android accepted the click request."
                answer
            }
        }
        if (proposal.choice.status != "context" && ConfirmPolicy.shouldSkip(ConfirmPreferences.skipConfirmations(this), proposal.snapshot.packageName, proposal.control.label)) {
            Diagnostics.record(this, "Auto-confirmed click • confirmation skip enabled")
            return runRoute(done) { service.confirm(proposal) }
        }
        offer(proposal)
        return false
    }

    private fun safeTapPoint(x: Int, y: Int): Boolean {
        if (shuttingDown || screenSuspended || !screenAccessible()) return false
        val root = overlayRoot ?: return false
        val location = IntArray(2)
        root.getLocationOnScreen(location)
        return root.visibility != View.VISIBLE ||
            x !in location[0] until (location[0]+root.width) || y !in location[1] until (location[1]+root.height)
    }

    private fun selectSpoken(service: ActwireAccessibilityService, snapshot: Snapshot, query: String,
                             target: Control, done: () -> Unit): Boolean {
        val result = service.spoken(snapshot, query, target)
        val proposal = result.proposal
        if (proposal == null) { reportProposal(result.message); return true }
        Diagnostics.record(this, "Spoken match selected • fresh target")
        return chooseProposal(service, proposal, done, true)
    }

    private fun controls(service: ActwireAccessibilityService, snapshot: Snapshot, items: List<Control>,
                         explicitNavigation: Boolean = false,
                         bounds: Map<Int, ControlBounds> = emptyMap()) =
        Options(if (snapshot.telegramUnreliable) "Telegram · partial list"
            else if (snapshot.telegramForum) "Forum topics" else "Controls", items.map { it.label }, { service.choicesCurrent(snapshot, items) }, { index, done ->
            val result = service.numbered(snapshot, items[index].id)
            if (result.proposal == null) { reportProposal(result.message); true }
            else chooseProposal(service, result.proposal, done, explicitNavigation)
        }, items.map { bounds[it.id] }, snapshot.windowId.takeIf { TelegramLabels.supported(snapshot.packageName) })

    private fun showHintPage(list: Options, requested: Int = 0) {
        val pages = EverydayPolicy.pageCount(list.labels.size)
        val page = requested.coerceIn(0, pages - 1)
        Diagnostics.record(this, "Showing ${list.labels.size} choices • page ${page + 1}")
        cue(CueEvent.CHOICE)
        val range = EverydayPolicy.pageRange(list.labels.size, page) ?: return
        val pageLabels = range.map { list.labels[it] }
        val badges = range.mapIndexedNotNull { index, offset ->
            list.bounds.getOrNull(offset)?.takeIf { it.isValid }?.let { ControlBadge(index + 1, it) }
        }
        val lines = pageLabels.mapIndexed { index, label -> "${index + 1}. $label" }
        clearProposal()
        proposalPanel?.choices(list.title, pageLabels, page, pages) { rowIndex ->
            val targetIndex = range.elementAtOrNull(rowIndex) ?: return@choices
            if (SystemClock.elapsedRealtime() >= hintExpires || !list.current()) {
                reportProposal("Choices changed or expired. Ask again.")
                return@choices
            }
            list.select(targetIndex) {}
        }
        if (activeFixture == null) edgeGlow?.setBadges(badges)
        activeFixture?.showResult(lines.joinToString("\n", "${list.title} ${page + 1}/$pages · say “two” or a name\n",
            if (pages > 1) "\nNext page / Previous page" else ""))
        val task = Runnable { clearProposal() }
        hideResult = task
        main.postDelayed(task, 15_000L)
        options = list
        hintExpires = SystemClock.elapsedRealtime() + 15_000L
        hintPage = page
    }

    /** Called only for a complete neural VAD endpoint on the main thread.
     * Return true to keep listening; a pending confirmation stops capture first. */
    private fun undoRecent(service: ActwireAccessibilityService, done: () -> Unit): Boolean {
        if (service.hasTextUndo()) return runRoute(done) { service.undoText() }
        val navigation = recentNavigation
        recentNavigation = null
        main.removeCallbacks(undoExpiry)
        if (navigation != null) {
            if (!navigation.accepts(SystemClock.elapsedRealtime(), service.discover())) {
                reportProposal("Screen changed; no verified navigation to undo."); return true
            }
            var accepted = false
            return runRoute(done, afterSettle = {
                if (accepted) {
                    val returned = service.stillCurrent(navigation.before)
                    if (returned) CommandTiming.current?.verified()
                    reportProposal(if (returned) "Returned to previous navigation controls." else "Back requested; previous screen not verified.")
                }
            }) {
                val result = service.goBack()
                accepted = result == "Android accepted Back."
                result
            }
        }
        // Only a real visible explicit Undo action can be proposed, never
        // guess Back will reverse a message, purchase, or deletion.
        val result = service.propose("click Undo", allowSuggestion = false)
        if (result.proposal != null) return chooseProposal(service, result.proposal, done, true)
        reportProposal("No verified recent action to undo. Say go back to return a screen.")
        return true
    }

    private fun dispatchFinal(finalText: String, sequenceDone: () -> Unit): Boolean {
        if (shuttingDown || handle == 0L || screenSuspended || !screenAccessible()) return false
        val command = VoiceCommand.parse(finalText)
        val phrase = EverydayPolicy.normLabel(finalText).trimEnd('.', '!', '?')
        val showChats = phrase in setOf("show chats", "show chat list", "show topics")
        val visualCommand = phrase in setOf("scan screen", "scan this screen", "show visual controls")
        if (command == VoiceCommand.Stop) {
            reportProposal("Listening stopped.")
            return false
        }
        // Explicit final media commands use the platform media key route, not
        // accessibility or an ambiguous "next" command. A visible choice
        // list keeps precedence over a bare play/pause word.
        if (command !is VoiceCommand.Type && options == null) {
            MediaCommand.parse(finalText)?.let { mediaCommand ->
                if (mediaCommand == MediaCommand.PLAY || mediaCommand == MediaCommand.TOGGLE) media.end()
                val session = capture ?: return false
                session.executingSequence = true
                var finished = false
                fun finishMedia() {
                    if (finished) return
                    finished = true
                    sequenceCancel = null
                    sequenceDone()
                }
                sequenceCancel = { finishMedia() }
                MediaCommands.dispatchVerified(this, mediaCommand) { result ->
                    if (!finished && capture === session && session.isRunning() && !shuttingDown) {
                        reportProposal(result.message)
                    }
                    finishMedia()
                }
                return true
            }
        }
        // A type/say payload remains literal; never parse it as a sequence or hint.
        val plan = if (command is VoiceCommand.Type) LocalPlan.None else ClickDecision.plan(finalText)
        if (plan != LocalPlan.Undo) clearUndo()
        // If a numbered Controls list is visible, try matching a spoken item name or
        // number FIRST (even when the label is "Back", "Home", "Send", etc.).
        val activeOptions = options
        if (activeOptions != null && command !is VoiceCommand.Type &&
            plan != LocalPlan.PageNext && plan != LocalPlan.PagePrevious && plan != LocalPlan.Hide) {
            val reply = EverydayPolicy.option(finalText)
            val service = ActwireAccessibilityService.current
            if (reply == "cancel" || reply == "never mind") { clearProposal(); return true }
            if (SystemClock.elapsedRealtime() >= hintExpires || !activeOptions.current()) {
                reportProposal("Choices changed or expired. Ask again."); return true
            }
            val number = (plan as? LocalPlan.Number)?.number ?: EverydayPolicy.choiceNumber(finalText)
            if (number != null) {
                val index = EverydayPolicy.pageRange(activeOptions.labels.size, hintPage)?.elementAtOrNull(number - 1)
                if (index == null) { showHintPage(activeOptions, hintPage); return true }
                return activeOptions.select(index, sequenceDone)
            }
            if (!looksCompound(finalText)) {
                val pageRange = EverydayPolicy.pageRange(activeOptions.labels.size, hintPage)
                if (pageRange != null) {
                    val pageIndices = pageRange.toList()
                    val pageRanked = SpokenMatch.rank(reply, pageIndices) { activeOptions.labels[it] }
                    pageRanked.direct?.let { return activeOptions.select(it, sequenceDone) }
                }
                val ranked = SpokenMatch.rank(reply, activeOptions.labels.indices.toList()) { activeOptions.labels[it] }
                val hits = ranked.matches
                if (hits.isNotEmpty()) {
                    ranked.direct?.let { return activeOptions.select(it, sequenceDone) }
                    showHintPage(Options(activeOptions.title, hits.map { activeOptions.labels[it] }, activeOptions.current, { i, done ->
                        activeOptions.select(hits[i], done)
                    }, hits.map { activeOptions.bounds.getOrNull(it) }, activeOptions.telegramWindow))
                    return true
                }
            }
            if (service != null && command == VoiceCommand.Unknown && plan == LocalPlan.None) {
                showHintPage(activeOptions, hintPage); return true
            }
        }
        // Evaluate bounded multi-step workflows and abstract nearby goals before falling back to
        // single-step Open/Maps (so "open telegram and show controls" isn't treated as one app name)
        // or single-step goal hints.
        val workflowEligible = command !is VoiceCommand.Type && !visualCommand && !showChats && options == null &&
            plan !is LocalPlan.Sequence && plan !is LocalPlan.Number && plan !is LocalPlan.Show &&
            plan !is LocalPlan.Hide && plan !is LocalPlan.Home && plan !is LocalPlan.Back &&
            plan !is LocalPlan.Undo && plan !is LocalPlan.ScrollDown && plan !is LocalPlan.ScrollUp &&
            plan !is LocalPlan.Send && plan !is LocalPlan.PageNext && plan !is LocalPlan.PagePrevious &&
            plan !is LocalPlan.Navigate
        val workflow = if (workflowEligible) ClickDecision.workflow(finalText) else null
        if (workflow != null) {
            Diagnostics.record(this, "Workflow • ${if (workflow.requiresReview) "review" else "auto"} • ${workflow.steps.size} step(s)")
            val service = ActwireAccessibilityService.current
            val setupState = AccessibilitySetup.state(this)
            if (service == null || setupState != AccessibilitySetup.State.CONNECTED) {
                showVoiceSetup(setupState)
                return false
            }
            if (workflow.requiresReview) {
                offerWorkflow(workflow)
                return false
            }
            return try {
                startWorkflow(workflow, service, sequenceDone)
            } catch (e: Exception) {
                Diagnostics.record(this, "Workflow failed • ${Diagnostics.failure(e)}")
                reportProposal("Plan unavailable; nothing started.")
                false
            }
        }
        Diagnostics.record(this, "Command • " + if (plan == LocalPlan.None) command.javaClass.simpleName else plan.javaClass.simpleName)
        if (!visualCommand && !showChats && options == null && command == VoiceCommand.Unknown && plan == LocalPlan.None) {
            val contextService = ActwireAccessibilityService.current
            val contextHelp = phrase in setOf("what can i do here", "what can i say here", "what can i say", "help here")
            val foreground = contextService?.foregroundPackage()
            val recognized = foreground != null && ContextCapabilities.recognized(foreground, finalText)
            if (contextService != null && (contextHelp || recognized)) {
                val snapshot = contextService.discover()
                if (snapshot == null || snapshot.packageName != foreground) {
                    reportProposal("No eligible screen controls. Return to your app and try again.")
                    return true
                }
                if (contextHelp) {
                    reportProposal(ContextCapabilities.guidance(snapshot))
                    return true
                }
                val proposal = contextService.contextual(snapshot, finalText).proposal
                if (proposal != null) return chooseProposal(contextService, proposal, sequenceDone, false)
                reportProposal(ContextCapabilities.guidance(snapshot) + " No unique context target.")
                return true
            }
            val hint = when (Native.goalHint(finalText.toByteArray(Charsets.UTF_8))) {
                1 -> "Show controls"
                2 -> "Scroll down"
                3 -> "Go back"
                4 -> "Pause music"
                else -> null
            }
            reportProposal(if (hint != null) "Try saying “$hint”."
                else "Try open <app>, show controls, type <words>, go home, scroll down, or stop listening.")
            return true
        }
        val service = ActwireAccessibilityService.current
        val setupState = AccessibilitySetup.state(this)
        if (service == null || setupState != AccessibilitySetup.State.CONNECTED) {
            showVoiceSetup(setupState)
            return false
        }
        return try {
            if (showChats) {
                val screen = service.discoverWithBounds()
                val rows = screen?.snapshot?.controls.orEmpty().filter { it.telegramBounds != null }
                    .sortedBy { it.telegramBounds?.top }
                if (screen == null || rows.isEmpty()) {
                    reportProposal("No Telegram rows available. Open the chat list, pause scrolling and try again.")
                } else {
                    showHintPage(controls(service, screen.snapshot, rows, explicitNavigation = true, bounds = screen.bounds))
                }
                return true
            }
            if (visualCommand) return scanVisual(service, null, sequenceDone)
            val list = options
            val reply = EverydayPolicy.option(finalText)
            if (list != null && command !is VoiceCommand.Type &&
                (plan == LocalPlan.PageNext || plan == LocalPlan.PagePrevious)) {
                if (SystemClock.elapsedRealtime() >= hintExpires || !list.current()) {
                    reportProposal("Choices changed or expired. Ask again."); return true
                }
                showHintPage(list, hintPage + if (plan == LocalPlan.PageNext) 1 else -1)
                return true
            }
            when (plan) {
                is LocalPlan.Sequence -> {
                    if (!startSequence(plan.steps, service, sequenceDone))
                        reportProposal("Multi-action sequences are limited to the local test page. Nothing clicked.")
                    return true
                }
                is LocalPlan.Open -> {
                    val appRank = service.appMatches(plan.app)
                    val apps = appRank.matches
                    Diagnostics.match(this, "open app", plan.app, apps, appRank) { it.first }
                    val app = appRank.direct
                    // Prefer an explicit app identity, then ordinary visible
                    // controls; a weak app-name match must not steal a chat.
                    val appExplicit = app != null && NavigationPolicy.strongMatch(plan.app, app.first)
                    if (SpokenMatch.openRoute(appExplicit, apps.size, false, 0) == SpokenMatch.OpenRoute.APP && app != null)
                        return runRoute(sequenceDone) { service.openApp(app) }
                    val screen = service.discoverWithBounds()
                    val ranked = screen?.let { SpokenMatch.rank(plan.app, it.snapshot.controls) { c -> c.label } }
                    if (screen != null && ranked != null) {
                        Diagnostics.match(this, "open control", plan.app, screen.snapshot.controls, ranked, { it.traceableLabel }) { it.label }
                    }
                    val target = ranked?.direct?.takeIf { !NavigationPolicy.consequential(plan.app) }
                    val route = SpokenMatch.openRoute(false, apps.size, target != null, ranked?.matches?.size ?: 0)
                    if (route == SpokenMatch.OpenRoute.CONTROL && screen != null && target != null)
                        return selectSpoken(service, screen.snapshot, plan.app, target, sequenceDone)
                    if (route == SpokenMatch.OpenRoute.APP_CHOICES) {
                        showHintPage(Options("Which app?", apps.map { (name, component) ->
                            if (apps.count { it.first == name } > 1) "$name (${component.packageName})" else name
                        }, { service.apps(plan.app) == apps }, { i, done ->
                            runRoute(done) { service.openApp(apps[i]) }
                        }))
                        return true
                    }
                    if (screen == null || ranked == null || ranked.matches.isEmpty()) { reportProposal("No matching app or control. Say scan screen for optional OCR."); return true }
                    val choices = controls(service, screen.snapshot, ranked.matches, explicitNavigation = true, bounds = screen.bounds)
                    showHintPage(choices)
                    return true
                }
                is LocalPlan.Maps -> return runRoute(sequenceDone) { service.searchMaps(plan.place) }
                is LocalPlan.Navigate -> return runRoute(sequenceDone) { service.navigateMaps(plan.destination) }
                is LocalPlan.PlayQuery -> {
                    media.end()
                    return runRoute(sequenceDone) { MediaCommands.playQuery(this, plan.query) }
                }
                LocalPlan.Home -> return runRoute(sequenceDone) { service.goHome() }
                LocalPlan.Back -> return runRoute(sequenceDone) { service.goBack() }
                LocalPlan.Undo -> return undoRecent(service, sequenceDone)
                LocalPlan.ScrollDown -> return runRoute(sequenceDone) { service.scroll(true) }
                LocalPlan.ScrollUp -> return runRoute(sequenceDone) { service.scroll(false) }
                LocalPlan.Send -> {
                    val result = service.propose("click send", allowSuggestion = false)
                    if (result.proposal == null) { reportProposal(result.message); return true }
                    return chooseProposal(service, result.proposal, sequenceDone, true)
                }
                LocalPlan.Show -> {
                    val discovery = service.discoverWithBounds()
                    if (discovery == null) reportProposal("No eligible visible accessibility controls. Say scan screen for optional OCR.")
                    else {
                        val items = if (TelegramLabels.supported(discovery.snapshot.packageName))
                            discovery.snapshot.controls.sortedWith(compareBy<Control> { discovery.bounds[it.id]?.top ?: Int.MAX_VALUE }
                                .thenBy { discovery.bounds[it.id]?.left ?: Int.MAX_VALUE })
                        else discovery.snapshot.controls
                        showHintPage(controls(service, discovery.snapshot, items, explicitNavigation = true, bounds = discovery.bounds))
                    }
                    return true
                }
                LocalPlan.PageNext, LocalPlan.PagePrevious, is LocalPlan.Number -> {
                    reportProposal("Say show controls first.")
                    return true
                }
                LocalPlan.Hide -> { reportProposal("Control numbers hidden."); return true }
                LocalPlan.None -> Unit
            }
            when (command) {
                is VoiceCommand.Type -> { reportProposal(service.type(command.payload)); true }
                VoiceCommand.Back -> { reportProposal(service.goBack()); false }
                is VoiceCommand.Click -> {
                    if (looksCompound(command.text)) {
                        reportProposal("Sequence not accepted. Use 2–4 exact local test commands; nothing clicked.")
                        return true
                    }
                    val result = service.propose(command.text)
                    val proposal = result.proposal
                    if (proposal?.choice?.isExact == true) {
                        val exactRanking = SpokenMatch.rank(reply, proposal.snapshot.controls) { it.label }
                        Diagnostics.match(this, "exact click", reply, proposal.snapshot.controls, exactRanking, { it.traceableLabel }) { it.label }
                        if (exactRanking.direct != proposal.control && exactRanking.matches.isNotEmpty()) {
                            showHintPage(controls(service, proposal.snapshot, exactRanking.matches, explicitNavigation = true))
                            return true
                        }
                    }
                    if (proposal?.choice?.isExact != true && ClickDecision.preflight(command.text)) {
                        val discovery = service.discoverWithBounds()
                        if (discovery != null) {
                            val ranked = SpokenMatch.rank(reply, discovery.snapshot.controls) { it.label }
                            Diagnostics.match(this, "click", reply, discovery.snapshot.controls, ranked, { it.traceableLabel }) { it.label }
                            val choices = controls(service, discovery.snapshot, ranked.matches, explicitNavigation = true, bounds = discovery.bounds)
                            ranked.direct?.takeIf { !NavigationPolicy.consequential(reply) }?.let { target ->
                                return selectSpoken(service, discovery.snapshot, reply, target, sequenceDone)
                            }
                            if (ranked.matches.isNotEmpty()) { showHintPage(choices); return true }
                        }
                    }
                    if (proposal == null) {
                        if (VisualOcrSettings.enabled(this) && ClickDecision.preflight(command.text) && !NavigationPolicy.consequential(reply))
                            scanVisual(service, command.text, sequenceDone)
                        else { reportProposal(result.message + if (!VisualOcrSettings.enabled(this)) "\nSay scan screen after enabling Screen OCR in settings." else ""); true }
                    }
                    else if (proposal.choice.isSuggestion) {
                        // Clarify a fuzzy suggestion by name or number; don't
                        // treat a suggestion as an already selected target.
                        showHintPage(controls(service, proposal.snapshot, listOf(proposal.control), explicitNavigation = true))
                        true
                    } else chooseProposal(service, proposal, sequenceDone, proposal.choice.isExact)
                }
                else -> true
            }
        } catch (e: Exception) {
            Diagnostics.record(this, "Command failed • ${Diagnostics.failure(e)}")
            reportProposal("No eligible action; outcome unverified.")
            false
        }
    }
    /** One explicit OCR request at a time; same decision gate as route settling.
     * Text stays in volatile choices, and no pixel-only action auto-dispatches. */
    private fun scanVisual(service: ActwireAccessibilityService, command: String?, done: () -> Unit): Boolean {
        if (!VisualOcrSettings.enabled(this)) { reportProposal("Screen OCR is off. Hold ruby to enable it in settings."); return true }
        val session = capture ?: return false
        reportProposal(if (command == null) "Scanning screen · OCR" else "No accessibility match · scanning screen with OCR", 8000L)
        val request = OcrRequest()
        ocrRequest = request
        session.executingSequence = true
        var finished = false
        fun live() = !finished && ocrRequest === request && request.active() && capture === session && session.isRunning() && !shuttingDown
        fun finish() {
            if (finished) return
            finished = true
            request.cancel()
            if (ocrRequest === request) ocrRequest = null
            sequenceCancel = null
            done()
        }
        sequenceCancel = { finish() }
        main.postDelayed({
            if (live()) { finish(); reportProposal("Screen OCR timed out. Nothing clicked.") }
        }, 7000L)
        VisualOcr.scan(service, request) { snapshot ->
            if (!live()) { finish(); return@scan }
            finish()
            if (snapshot == null || snapshot.lines.isEmpty()) {
                reportProposal("Screen OCR unavailable or no eligible text. Nothing clicked.")
                return@scan
            }
            val lines = if (command == null) snapshot.lines else {
                // Rank OCR candidates with Blood, but never construct a semantic
                // action proposal or auto-click a returned pixel-only target.
                val fake = Snapshot(0, snapshot.window.pkg, snapshot.window.id, "", snapshot.lines.mapIndexed { i, row ->
                    Control(i+1, emptyList(), row.text, "", "OCR")
                })
                val ranked = ClickDecision.rank(command, fake)
                val query = EverydayPolicy.option(command)
                val exact = snapshot.lines.filter { EverydayPolicy.normLabel(it.text) == query }
                when {
                    exact.isNotEmpty() -> exact
                    TelegramLabels.supported(snapshot.window.pkg) -> SpokenMatch.rank(query, snapshot.lines) { it.text }.matches
                        .ifEmpty { snapshot.lines.filterIndexed { i, _ -> ranked.valid && i + 1 == ranked.id } }
                    ranked.valid && ranked.id in 1..snapshot.lines.size -> listOf(snapshot.lines[ranked.id - 1])
                    else -> emptyList()
                }
            }
            if (lines.isEmpty()) { reportProposal("OCR found text but no matching target. Say scan screen."); return@scan }
            val options = Options("Visual · OCR", lines.map { it.text }, { VisualOcr.window(service)==snapshot.window && SystemClock.elapsedRealtime()<snapshot.expires }, { index, selDone ->
                val sel = OcrSelection(snapshot, lines[index])
                if (ConfirmPolicy.shouldSkip(ConfirmPreferences.skipConfirmations(this), snapshot.window.pkg, lines[index].text)) {
                    capture?.executingSequence = true
                    confirmVisual(sel)
                    selDone()
                    true
                } else {
                    offerVisual(sel)
                    false
                }
            }, lines.map {
                val w = snapshot.window.bounds
                ControlBounds(w.left + it.box.left, w.top + it.box.top, w.left + it.box.right, w.top + it.box.bottom)
            }, snapshot.window.id.takeIf { TelegramLabels.supported(snapshot.window.pkg) })
            showHintPage(options)
            watchVisual(service, snapshot.window)
        }
        return true
    }
    private fun watchVisual(service: ActwireAccessibilityService, original: OcrWindow) {
        visualWatcher?.let { main.removeCallbacks(it) }
        val watch=object: Runnable {
            override fun run() {
                if (visualWatcher !== this) return
                if (VisualOcr.window(service)!=original) reportProposal("Screen changed. Visual choices cleared.")
                else main.postDelayed(this,350L)
            }
        }
        visualWatcher=watch
        main.postDelayed(watch,350L)
    }
    private fun clearVisualMarker() {
        visualMarker?.let { v -> try { windows?.removeViewImmediate(v) } catch (_:RuntimeException) {} }
        visualMarker = null
    }
    private fun offerVisual(selection: OcrSelection) {
        cue(CueEvent.CHOICE)
        clearProposal()
        pendingVisual = selection
        ActwireAccessibilityService.current?.let { watchVisual(it, selection.snapshot.window) }
        proposalPanel?.visualProposal(selection.line.text)
        // Selected OCR line is outlined without intercepting user touches.
        val b=selection.line.box
        val w=selection.snapshot.window.bounds
        val marker=object: View(this) {
            val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color=RubyUi.ruby; style=android.graphics.Paint.Style.STROKE; strokeWidth=4f
            }
            override fun onDraw(canvas: android.graphics.Canvas) {
                val p=IntArray(2); getLocationOnScreen(p)
                canvas.drawRoundRect((w.left+b.left-p[0]).toFloat(),(w.top+b.top-p[1]).toFloat(),
                    (w.left+b.right-p[0]).toFloat(),(w.top+b.bottom-p[1]).toFloat(),8f,8f,paint)
            }
        }
        try {
            windows?.addView(marker, WindowManager.LayoutParams((b.width+16).coerceAtLeast(16), (b.height+16).coerceAtLeast(16),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT).apply { gravity=Gravity.TOP or Gravity.START; x=w.left+b.left-8; y=w.top+b.top-8; alpha=0.7f })
            visualMarker=marker
        } catch (_: RuntimeException) { /* outline unavailable; never bypass visual review */ }
        if (visualMarker == null) { reportProposal("Could not highlight visual target. Nothing clicked."); return }
        val task=Runnable { if(pendingVisual===selection) reportProposal("Visual choice expired. Nothing clicked.") }
        expiry=task
        main.postDelayed(task,(selection.snapshot.expires-SystemClock.elapsedRealtime()).coerceAtLeast(0L))
    }
    private fun confirmVisual(selection: OcrSelection) {
        if (shuttingDown || (capture != null && capture?.executingSequence != true)) {
            reportProposal("Wait until the microphone stops. Nothing clicked."); return
        }
        val service=ActwireAccessibilityService.current ?: run { reportProposal("Accessibility unavailable. Nothing clicked."); return }
        reportProposal("Scanning screen · OCR recheck", 8000L)
        val request=OcrRequest()
        ocrRequest=request
        main.postDelayed({ if(ocrRequest===request) reportProposal("Visual recheck timed out. Nothing clicked.") },7000L)
        VisualOcr.confirm(service,selection,request,{ x,y ->
            val root=overlayRoot
            if (root==null) false else {
                val location=IntArray(2); root.getLocationOnScreen(location)
                x !in location[0] until (location[0]+root.width) || y !in location[1] until (location[1]+root.height)
            }
        }) { answer -> if (ocrRequest===request && request.active()) reportProposal(answer) }
    }

    private fun showVoiceSetup(state: AccessibilitySetup.State) {
        Diagnostics.record(this, "Accessibility unavailable • ${state.name}")
        cue(CueEvent.ERROR)
        clearProposal()
        proposalPanel?.setupRequired(state)
        activeFixture?.showSetup(state)
        val task = Runnable { proposalPanel?.clear(); activeFixture?.clearProposal(); hideResult = null }
        hideResult = task
        main.postDelayed(task, 20_000L)
    }
    /** Long-press is an explicit user gesture. Invalidate any queued speech or
     * proposal before opening Actwire itself; keep the armed overlay enabled. */
    private fun openSettingsFromHud() {
        if (shuttingDown || handle == 0L || screenSuspended || !screenAccessible()) return
        Diagnostics.record(this, "Settings opened from ruby hold")
        cue(CueEvent.MENU_OPEN)
        capture?.requestStop(discardSpeech = true)
        sequenceCancel?.invoke()
        clearProposal()
        transcript = ""
        update(0)
        try {
            startActivity(Intent(this, SettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: RuntimeException) {
            reportProposal("Android couldn't open Actwire. Open the app manually.")
        }
    }

    private fun openVoiceSetup() {
        // An explicit user tap opens the public system Settings screen. The command is not queued.
        clearProposal()
        if (!AccessibilitySetup.openSettings(this)) reportProposal("Open Android Accessibility settings manually. No command was queued.")
    }
    private fun cancelProposal() { reportProposal("Cancelled. Nothing clicked.") }
    private fun confirmProposal() {
        if (screenSuspended || !screenAccessible() || shuttingDown) { clearProposal(); return }
        val visual = pendingVisual
        if (visual != null) { confirmVisual(visual); return }
        val workflow = pendingWorkflow
        if (workflow != null) {
            pendingWorkflow = null
            expiry?.let { main.removeCallbacks(it) }
            expiry = null
            val service = ActwireAccessibilityService.current
            if (SystemClock.elapsedRealtime() >= workflow.expiresAt || service == null || shuttingDown ||
                AccessibilitySetup.state(this) != AccessibilitySetup.State.CONNECTED) {
                reportProposal("Plan expired or accessibility unavailable. Nothing started.")
                return
            }
            startWorkflow(workflow.plan, service) {}
            return
        }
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
    private fun disposeOverlay() {
        overlayRoot?.let { try { windows?.removeViewImmediate(it) } catch (_: RuntimeException) {} }
        overlayRoot = null
        edgeGlow?.let {
            it.dispose()
            try { windows?.removeViewImmediate(it) } catch (_: RuntimeException) {}
        }
        edgeGlow = null
        hudPresentation?.dispose()
        hudPresentation = null
        proposalPanel = null
        chip = null
    }
    override fun onDestroy() {
        Diagnostics.record(this, "Listener service stopped")
        val wasArmed=armed
        shuttingDown = true
        armed = false
        CueAudio.stopPlayback()
        media.end()
        clearUndo()
        sequenceCancel?.invoke()
        clearProposal()
        activeFixture?.serviceStopped()
        activeFixture = null
        if (current === this) current = null
        val ending = capture
        ending?.requestStop(discardSpeech = true)
        capture = null
        // If PCM started, its worker owns reservation until AudioRecord has
        // released and the ASR worker has stopped. A destroyed service cannot
        // emit a disarm cue while its old microphone is still recording.
        if (ending?.workerStarted != true) {
            CueAudio.release(this)
            if (wasArmed && !screenSuspended && screenAccessible()) CueAudio.play(this,CueEvent.DISARM)
        }
        transcript = ""
        if (handle != 0L) {
            Native.cancel(handle)
            Native.close(handle)
            handle = 0L
        }
        disposeOverlay()
        if (receiverRegistered) {
            unregisterReceiver(screenOff)
            receiverRegistered = false
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        foreground = false
        ListenerStartup.stopped()
        super.onDestroy()
    }
    private class AudioFrame {
        val pcm = ShortArray(512)
        var readAt = 0L
    }

    private inner class Capture(private val epoch: Long, private val deadline: Long, private val attempt: Int, private val tap: Long) : Runnable {
        var workerStarted = false
            private set
        fun launch() {
            check(!workerStarted)
            workerStarted = true
            Thread(this, "actwire-pcm").start()
        }
        private val began = SystemClock.elapsedRealtime()
        private fun event(detail: String) {
            Diagnostics.record(this@CaptureService, "Capture $epoch +${SystemClock.elapsedRealtime() - began}ms • $detail")
        }
        private val lock = Any()
        private val assist = SpeechAssistPreferences.get(this@CaptureService)
        private val continuity = InputContinuity()
        private val counters = CaptureCounters()
        @Volatile private var interrupted: InputInterruption? = null
        @Volatile private var cancelled = false
        @Volatile private var stopRequested = false
        @Volatile private var discard = false
        @Volatile private var captureDone = false
        @Volatile var executingSequence = false
        fun isRunning() = !cancelled && !discard && !asrFailed
        @Volatile private var asrFailed = false
        @Volatile private var asrReady = false
        private val initialized = CountDownLatch(1)
        // Limit inference backlog to about 2 seconds; fail rather than replay stale audio.
        private val queue = ArrayBlockingQueue<AudioFrame>(64)
        // The producer and consumer can each own one extra frame.
        private val available = ArrayBlockingQueue<AudioFrame>(66).apply { repeat(66) { add(AudioFrame()) } }
        private fun recycle(frame: AudioFrame) {
            frame.pcm.fill(0)
            frame.readAt = 0L
            available.add(frame)
        }
        private val gate = UtteranceGate()
        private val bufferLock = Any()
        private val bufferGate = SpeechBufferGate()
        private var cueUntil=0L
        private var cueWindowClosed=true
        fun decisionCue(event: CueEvent) {
            synchronized(bufferLock) {
                if(cancelled || discard || cueWindowClosed || bufferGate.mode!=SpeechBufferGate.Mode.DECIDING) return
                val wait=CueAudio.play(this@CaptureService,event,duringDecision=true)
                if(wait>0) cueUntil=maxOf(cueUntil,SystemClock.elapsedRealtime()+wait)
            }
        }
        private fun drainAudio() { while (true) { recycle(queue.poll() ?: break) } }
        private fun acceptingAudio() = synchronized(bufferLock) { bufferGate.accepting() }
        private fun overflowed() = synchronized(bufferLock) { bufferGate.mode == SpeechBufferGate.Mode.OVERFLOW }
        private fun stopBuffer() = synchronized(bufferLock) { bufferGate.stop(); drainAudio() }
        private var record: AudioRecord? = null

        private fun observeInput(mic: AudioRecord) {
            if (cancelled) return
            val route = try { mic.routedDevice?.id } catch (_: RuntimeException) { return }
            val silenced = try { mic.activeRecordingConfiguration?.isClientSilenced } catch (_: RuntimeException) { null }
            val reason = continuity.observe(route, silenced) ?: return
            if (interrupted != null) return
            interrupted = reason
            event("Input interrupted • ${reason.name}")
            requestStop(discardSpeech = true)
        }

        fun requestStop(discardSpeech: Boolean = true) {
            main.post {
                if (capture === this) {
                    CueAudio.stopPlayback()
                    media.end()
                    clearUndo()
                }
            }
            stopRequested = true
            stopWorkers(discardSpeech)
        }
        private fun stopWorkers(discardSpeech: Boolean) {
            if (discardSpeech) discard = true
            cancelled = true
            stopBuffer()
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
                val out = ByteArray(16 * 1024)
                var speechId = 0L
                var lastVoice = 0L
                var rearmStarted: Long? = null
                try {
                    if (cancelled) return
                    val initStarted = System.nanoTime()
                    entered = Native.asrThreadEnter()
                    check(entered) { "Cannot initialize local ASR runtime" }
                    val modelStart = System.nanoTime()
                    val model = LocalAsr.open(this@CaptureService)
                    desk = model.handle
                    val modelUs = (System.nanoTime() - modelStart) / 1000
                    if (cancelled) return
                    vad = Native.vadOpen(desk)
                    check(vad != 0L) { "Cannot initialize neural VAD" }
                    check(Native.asrBegin(desk)) { "Cannot initialize local ASR" }
                    val initUs = (System.nanoTime() - initStarted) / 1000
                    asrReady = true
                    initialized.countDown()
                    event("us init=$initUs model=$modelUs cached=${if (model.cached) 1 else 0} dotprod=${if (Native.asrDotprod()) 1 else 0}")
                    while (!discard && !cancelled) {
                        if (overflowed()) {
                            rearmStarted = null
                            synchronized(bufferLock) { drainAudio() }
                            check(Native.asrBegin(desk)) { "Cannot reset ASR" }
                            check(Native.streamReset(vad, true)) { "Cannot reset neural VAD" }
                            val count = synchronized(bufferLock) { bufferGate.resume() }
                            if (count != null) {
                                counters.dropped.addAndGet(count.toLong())
                                counters.overflows.incrementAndGet()
                                event("Audio backpressure recovered • dropped=$count")
                                publish("Speech busy · wait for quiet")
                            }
                            continue
                        }
                        val frame = queue.poll(100, TimeUnit.MILLISECONDS)
                        if (frame == null) {
                            if (captureDone) break
                            continue
                        }
                        val audio = frame.pcm
                        try {
                            if (!acceptingAudio()) continue
                            val status = Native.streamFrame(vad, audio)
                            val code = SpeechFrame.event(status)
                            if (status and SpeechFrame.VOICED != 0) lastVoice = frame.readAt
                            val ending = code == SpeechFrame.END
                            val endpointAt = if (ending) System.nanoTime() else 0L
                            when (code) {
                                SpeechFrame.READY -> {
                                    rearmStarted?.let { event("id=$speechId us rearm=${(System.nanoTime() - it) / 1000}") }
                                    rearmStarted = null
                                    publish("Ready · speak now")
                                }
                                SpeechFrame.START -> publish("Hearing speech…")
                                SpeechFrame.TOO_LONG -> {
                                    check(Native.asrBegin(desk)) { "Cannot reset ASR" }
                                    publish("Phrase too long. Pause and try a short command.")
                                }
                            }
                            if (status and SpeechFrame.DECODE == 0) continue
                            val count = Native.streamRead(desk, vad, out)
                            check(count in 0..out.size) { "ASR returned no transcript packet" }
                            val result = String(out, 0, count, Charsets.UTF_8)
                            out.fill(0, 0, count)
                            if (!ending) {
                                publish(result)
                                continue
                            }
                            val finalAt = System.nanoTime()
                            // Freeze the producer BEFORE queuing main-thread work.
                            // A full queue during inference invalidates this phrase.
                            val decisionStarted = synchronized(bufferLock) {
                                if (!bufferGate.beginDecision(queue.size)) false
                                else { drainAudio(); cueUntil=0L; cueWindowClosed=false; true }
                            }
                            if (!decisionStarted) continue
                            val id = ++speechId
                            counters.finals.incrementAndGet()
                            val timing = CommandTiming(lastVoice)
                            val endpointUs = (endpointAt - lastVoice) / 1000
                            val finalUs = (finalAt - endpointAt) / 1000
                            val consumed = CountDownLatch(1)
                            val ticket = DecisionTicket()
                            val decisionAt = SystemClock.elapsedRealtime()
                            main.post {
                                try {
                                    // Final preflight catches a microphone change before dispatch,
                                    // even if the OEM's routing callback arrived late.
                                    if (capture === this && !cancelled) {
                                        synchronized(lock) { record }?.let(::observeInput)
                                    }
                                    if (capture === this && handle != 0L && !discard && !cancelled && ticket.claim() && gate.accept(id)) {
                                        transcript = "Working · pause"
                                        update(lastLevel)
                                        // A deliberate request marker is optional. It is not
                                        // speaker identification; unprefixed Stop always wins.
                                        val command = AudioInputPolicy.command(result, assist.prefix,
                                            assist.prefix && VoiceCommand.parse(result) == VoiceCommand.Stop)
                                        val ignored = command == null && result.isNotBlank()
                                        if (ignored) {
                                            counters.prefixBlocked.incrementAndGet()
                                            event("Final ignored • explicit Actwire marker missing")
                                        }
                                        val keep = command == null || CommandTiming.during(timing) {
                                            dispatchFinal(command) { consumed.countDown() }
                                        }
                                        if (!keep) requestStop()
                                        else if (sequenceCancel == null && !cancelled) {
                                            transcript = if (ignored) "Ignored · say Actwire then a command" else result
                                            update(lastLevel)
                                        }
                                    }
                                } finally { if (sequenceCancel == null) consumed.countDown() }
                            }
                            while (!cancelled && !consumed.await(100, TimeUnit.MILLISECONDS)) {
                                // Only an unclaimed task may expire; a started
                                // Android operation is never replayed.
                                if (SystemClock.elapsedRealtime() - decisionAt >= 5_000L && ticket.expire()) {
                                    event("Decision expired before dispatch")
                                    consumed.countDown()
                                }
                            }
                            val decisionEnd = System.nanoTime()
                            main.post {
                                event("id=$id us endpoint=$endpointUs final=$finalUs decision=${(decisionEnd - finalAt) / 1000}")
                                event("id=$id ${timing.summary()}")
                            }
                            if (cancelled) { ticket.expire(); break }
                            // Keep the existing decision discard gate closed
                            // through the last permitted cue and playback tail.
                            // A lock-protected close prevents a late UI cue from
                            // racing the worker's transition back to PCM.
                            var playedCue=false
                            while(!cancelled) {
                                val remaining=synchronized(bufferLock) {
                                    playedCue=playedCue || cueUntil>0L
                                    val wait=(cueUntil-SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                                    if(wait==0L) cueWindowClosed=true
                                    wait
                                }
                                if(remaining==0L) break
                                Thread.sleep(minOf(remaining,40L))
                            }
                            if(cancelled) break
                            synchronized(bufferLock) { drainAudio() }
                            check(Native.asrBegin(desk)) { "Cannot reset ASR" }
                            executingSequence = false
                            val dropped = synchronized(bufferLock) { bufferGate.resume() } ?: break
                            counters.dropped.addAndGet(dropped.toLong())
                            check(Native.streamReset(vad, dropped > 0 || playedCue)) { "Cannot reset neural VAD" }
                            if (dropped > 0 || playedCue) {
                                rearmStarted = decisionEnd
                                event("Decision audio discarded • dropped=$dropped")
                                publish("Working done · wait for quiet")
                            } else {
                                event("id=$id us rearm=${(System.nanoTime() - decisionEnd) / 1000}")
                                publish("Ready · speak now")
                            }
                        } finally { recycle(frame) }
                    }
                } catch (e: Exception) {
                    asrFailed = !discard
                    if (asrFailed) event("Speech failed • ${Diagnostics.failure(e)} • queued=${queue.size}")
                    stopWorkers(true)
                } catch (e: LinkageError) {
                    asrFailed = !discard
                    if (asrFailed) event("Speech library failed • ${Diagnostics.failure(e)}")
                    stopWorkers(true)
                } finally {
                    initialized.countDown()
                    try { if (vad != 0L) Native.vadClose(vad) }
                    finally {
                        try { if (desk != 0L) Native.asrClose(desk) }
                        finally { if (entered) Native.asrThreadLeave() }
                    }
                    out.fill(0)
                    drainAudio()
                }
            }
        }

        override fun run() {
            var success = false
            var failure = false
            val pcm = ShortArray(512)
            var input = available.remove()
            var used = 0
            var bufferGeneration = 0L
            val effects = CaptureAudioEffects()
            var routing: android.media.AudioRouting.OnRoutingChangedListener? = null
            var recordingCallback: android.media.AudioManager.AudioRecordingCallback? = null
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
                    event(effects.configure(mic.audioSessionId, assist))
                    val listener = android.media.AudioRouting.OnRoutingChangedListener { observeInput(mic) }
                    routing = listener
                    try { mic.addOnRoutingChangedListener(listener, main) } catch (_: RuntimeException) {}
                    val callback = object : android.media.AudioManager.AudioRecordingCallback() {
                        override fun onRecordingConfigChanged(configs: MutableList<android.media.AudioRecordingConfiguration>) {
                            observeInput(mic)
                        }
                    }
                    recordingCallback = callback
                    try { mic.registerAudioRecordingCallback(mainExecutor, callback) } catch (_: RuntimeException) {}
                    mic.startRecording()
                    check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Mic did not start" }
                    mic
                }
                var lastRead = SystemClock.elapsedRealtime()
                var nextStatus = lastRead
                var last = 0L
                while (!cancelled && SystemClock.elapsedRealtime() < deadline) {
                    val read = active.read(pcm, 0, pcm.size, AudioRecord.READ_NON_BLOCKING)
                    val readAt = System.nanoTime()
                    if (read < 0) {
                        if (cancelled) break
                        event("AudioRecord.read returned $read")
                        error("PCM read failed")
                    }
                    if (read == 0) {
                        check(SystemClock.elapsedRealtime() - lastRead < 2_000L) { "PCM stalled" }
                        Thread.sleep(12)
                        continue
                    }
                    lastRead = SystemClock.elapsedRealtime()
                    counters.samples.addAndGet(read.toLong())
                    if (lastRead >= nextStatus) {
                        nextStatus = lastRead + 250L
                        // A silenced recorder can still return successful reads;
                        // poll as a fallback if an OEM omits a callback.
                        observeInput(active)
                        if (cancelled) break
                    }
                    if (!success) {
                        success = true
                        event("Receiving audio • us tapToPcm=${(readAt - tap) / 1000}")
                        main.post {
                            if (capture === this && handle != 0L && !screenSuspended && screenAccessible() && isRunning() && Native.started(handle, epoch)) {
                                media.listening()
                                updatePhase()
                            }
                        }
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (now - last >= 80L) {
                        last = now
                        val level = Native.peak(pcm, read)
                        main.post { if (capture === this && handle != 0L) update(level) }
                    }
                    var chunk = input.pcm
                    val generation = synchronized(bufferLock) { bufferGate.generation }
                    if (generation != bufferGeneration) {
                        chunk.fill(0); used = 0; bufferGeneration = generation
                    }
                    if (executingSequence || !acceptingAudio()) {
                        synchronized(bufferLock) { bufferGate.discard() }
                        pcm.fill(0); chunk.fill(0); used = 0; continue
                    }
                    var at = 0
                    while (at < read && !discard && !asrFailed) {
                        val n = minOf(chunk.size - used, read - at)
                        System.arraycopy(pcm, at, chunk, used, n)
                        at += n
                        used += n
                        if (used == chunk.size) {
                            input.readAt = readAt
                            synchronized(bufferLock) {
                                if (!bufferGate.accepting() || bufferGate.generation != bufferGeneration) {
                                    bufferGate.discard()
                                    chunk.fill(0)
                                } else if (!queue.offer(input)) {
                                    bufferGate.overflow(queue.size)
                                    drainAudio()
                                    chunk.fill(0)
                                } else {
                                    input = available.remove()
                                    chunk = input.pcm
                                }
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
                if (failure) event("Capture failed • ${Diagnostics.failure(e)} • queued=${queue.size}")
            } catch (e: LinkageError) {
                failure = !cancelled
                if (failure) event("Audio library failed • ${Diagnostics.failure(e)}")
            } finally {
                synchronized(lock) {
                    record?.let {
                        routing?.let { listener -> try { it.removeOnRoutingChangedListener(listener) } catch (_: RuntimeException) {} }
                        recordingCallback?.let { callback -> try { it.unregisterAudioRecordingCallback(callback) } catch (_: RuntimeException) {} }
                        effects.close()
                        try { if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) it.stop() }
                        catch (_: IllegalStateException) {}
                        it.release()
                    }
                    record = null
                }
                pcm.fill(0)
                recycle(input)
                discard = true
                cancelled = true
                stopBuffer()
                val hadCapture = success
                if (hadCapture) main.post {
                    if (capture === this && handle != 0L) {
                        // Normal completion releases immediately when PCM ends.
                        // An actual failure may retry, so retain the lease until
                        // the final outcome instead of bouncing media volume.
                        if (stopRequested || SystemClock.elapsedRealtime() >= deadline || (!failure && !asrFailed))
                            media.end()
                        if (Native.stopped(handle, epoch)) updatePhase()
                    }
                }
                captureDone = true
                // Never wait for model inference on the UI thread. A disabled service drops results.
                asrThread.join()
                drainAudio()
                val failed = asrFailed || failure
                event(counters.summary())
                if (!failed) event(if (SystemClock.elapsedRealtime() >= deadline) "Time limit reached" else "Stopped")
                main.post {
                    if (capture !== this || handle == 0L) {
                        CueAudio.release(this@CaptureService)
                        return@post
                    }
                    sequenceCancel?.invoke()
                    clearUndo()
                    capture = null
                    if (failed && !stopRequested && pending == null && pendingVisual == null && attempt < 2 &&
                        SystemClock.elapsedRealtime() < deadline && !shuttingDown && !screenSuspended && screenAccessible()) {
                        startCapture(deadline, attempt + 1, tap)
                        return@post
                    }
                    media.end()
                    CueAudio.release(this@CaptureService)
                    if (interrupted != null) {
                        transcript = ""
                        Native.cancel(handle)
                        reportProposal(interrupted!!.message, event = CueEvent.ERROR)
                    } else if (failed && !stopRequested) {
                        transcript = ""
                        reportProposal(if (asrFailed) "Speech recognition stopped. Tap to retry."
                            else "Audio capture stopped. Tap to retry.")
                        Native.fail(handle, epoch)
                    } else {
                        if (hadCapture) Native.complete(handle,epoch) else Native.cancel(handle)
                        cue(CueEvent.LISTEN_STOP)
                    }
                    updatePhase()
                }
            }
        }
    }
}
