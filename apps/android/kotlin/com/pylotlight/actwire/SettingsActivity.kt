package com.pylotlight.actwire

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.Switch
import android.widget.SeekBar
import android.content.res.ColorStateList

/** Dedicated settings, separate from the home listener and command examples. */
class SettingsActivity : Activity() {
    private lateinit var permissionsStatus: TextView
    private lateinit var permissionsButton: Button
    private lateinit var mediaSwitch: Switch
    private lateinit var mediaLevel: SeekBar
    private lateinit var mediaTarget: TextView
    private lateinit var mediaStatus: TextView
    private var setupObserver: AccessibilitySetup.Observer? = null
    private val mediaObserver: () -> Unit = { if (::mediaStatus.isInitialized) mediaStatus.text = MediaAttenuationStatus.text }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        CueAudio.prepare(this)
        val (scroll, body) = RubyUi.page(this)
        val header = RubyUi.row(this)
        header.addView(RubyUi.heading(this, "Settings"), RubyUi.weighted())
        val back = RubyUi.quiet(this, "Home", cue = CueEvent.CANCEL)
        header.addView(back)
        RubyUi.add(body, header)
        RubyUi.add(body, RubyUi.button(this, "Updates & changelog ›", cue = CueEvent.MENU_OPEN).apply {
            setOnClickListener { startActivity(Intent(context, UpdatesActivity::class.java)) }
        }, 16)
        back.setOnClickListener {
            if (isTaskRoot) startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish()
        }
        RubyUi.section(body, "Listening settings", 24)
        val sound = RubyUi.card(this)
        val mediaHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        mediaHeader.addView(RubyUi.text(this, "Lower media while listening", 16, RubyUi.ink, true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        mediaSwitch = Switch(this).apply {
            contentDescription = "Lower media while listening"
            thumbTintList = ColorStateList.valueOf(RubyUi.ruby)
            minHeight = dp(48)
        }
        mediaHeader.addView(mediaSwitch)
        RubyUi.add(sound, mediaHeader)
        mediaTarget = RubyUi.text(this, "", 20, RubyUi.ruby, true)
        RubyUi.add(sound, mediaTarget, 4)
        mediaLevel = SeekBar(this).apply {
            max = 100
            keyProgressIncrement = 5
            progressTintList = ColorStateList.valueOf(RubyUi.ruby)
            thumbTintList = ColorStateList.valueOf(RubyUi.ruby)
            contentDescription = "Target media volume while listening"
            minimumHeight = dp(48)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        RubyUi.add(sound, mediaLevel, 4)
        val ends = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        ends.addView(RubyUi.text(this, "0% · Mute", 12, RubyUi.muted), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        ends.addView(RubyUi.text(this, "100% · No reduction", 12, RubyUi.muted))
        RubyUi.add(sound, ends)
        RubyUi.add(sound, RubyUi.text(this, "Absolute media volume, rounded to Android's steps. Quieter media stays quiet. Changes apply next listening session.", 12, RubyUi.muted), 8)
        mediaStatus = RubyUi.text(this, MediaAttenuationStatus.text, 13, RubyUi.secondary)
        RubyUi.add(sound, mediaStatus, 8)
        RubyUi.add(body, sound, 8)
        val cues=RubyUi.button(this,"Sound feedback ›",cue=CueEvent.MENU_OPEN)
        RubyUi.add(body,cues,12)
        cues.setOnClickListener {
            startActivity(Intent(this,SoundSettingsActivity::class.java))
        }
        val preference = MediaPreferences.get(this)
        mediaSwitch.isChecked = preference.enabled
        mediaLevel.progress = preference.safePercent
        fun updateMedia() {
            val enabled = mediaSwitch.isChecked
            val level = mediaLevel.progress
            mediaTarget.text = if (!enabled) "Off" else if (level == 0) "0% · Mute" else "$level% media target"
            mediaLevel.isEnabled = enabled
            mediaLevel.contentDescription = "Target media volume while listening, $level percent"
        }
        updateMedia()
        mediaSwitch.setOnCheckedChangeListener { _, enabled ->
            CueAudio.play(this, CueEvent.UI_TAP)
            MediaPreferences.save(this, MediaPreference(enabled, mediaLevel.progress))
            updateMedia()
        }
        mediaLevel.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) MediaPreferences.save(this@SettingsActivity, MediaPreference(mediaSwitch.isChecked, progress))
                updateMedia()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) { CueAudio.play(this@SettingsActivity, CueEvent.UI_TAP) }
        })

        val speechCard = RubyUi.card(this)
        RubyUi.add(speechCard, RubyUi.text(this, "Noisy environments", 16, RubyUi.ink, true))
        var assist = SpeechAssistPreferences.get(this)
        fun assistSwitch(label: String, explanation: String, checked: Boolean, change: (SpeechAssist, Boolean) -> SpeechAssist) {
            val row = RubyUi.row(this)
            row.addView(RubyUi.text(this, label, 15, RubyUi.ink), RubyUi.weighted())
            val control = Switch(this).apply {
                contentDescription = label
                isChecked = checked
                minHeight = dp(48)
            }
            row.addView(control)
            RubyUi.add(speechCard, row, 8)
            RubyUi.add(speechCard, RubyUi.text(this, explanation, 12, RubyUi.muted), 4)
            control.setOnCheckedChangeListener { _, enabled ->
                assist = change(assist, enabled)
                SpeechAssistPreferences.save(this, assist)
                CueAudio.play(this, CueEvent.UI_TAP)
            }
        }
        assistSwitch("Noise reduction", "Use Android's session noise suppressor when supported. Device support and quality vary.",
            assist.noiseSuppression) { a, enabled -> a.copy(noiseSuppression = enabled) }
        assistSwitch("Echo reduction (experimental)", "Request Android's acoustic echo canceller. It may help with device playback, but does not isolate your voice.",
            assist.echoCancellation) { a, enabled -> a.copy(echoCancellation = enabled) }
        assistSwitch("Require Actwire before commands", "Say “Actwire, Open music” to reduce accidental background speech commands. Stop remains available. This is a spoken marker, not speaker recognition.",
            assist.prefix) { a, enabled -> a.copy(prefix = enabled) }
        RubyUi.add(speechCard, RubyUi.text(this, "Changes apply next capture. Use headphones or lower media for competing voices; no voiceprint is stored.", 12, RubyUi.secondary), 8)
        RubyUi.add(body, speechCard, 12)

        RubyUi.section(body, "Click confirmations", 24)
        val confirmCard = RubyUi.card(this)
        val confirmRow = RubyUi.row(this)
        confirmRow.addView(RubyUi.text(this, "Skip routine click confirmations", 16, RubyUi.ink, true), RubyUi.weighted())
        val confirmSwitch = Switch(this).apply {
            contentDescription = "Skip routine click confirmations"
            thumbTintList = ColorStateList.valueOf(RubyUi.ruby)
            isChecked = ConfirmPreferences.skipConfirmations(this@SettingsActivity)
            minHeight = dp(48)
        }
        confirmRow.addView(confirmSwitch)
        RubyUi.add(confirmCard, confirmRow)
        RubyUi.add(confirmCard, RubyUi.text(this, "Run uniquely matched ordinary controls immediately. Semantic suggestions, ambiguous and sensitive actions still need review.", 13, RubyUi.secondary), 4)
        confirmSwitch.setOnCheckedChangeListener { _, checked ->
            CueAudio.play(this, CueEvent.UI_TAP)
            ConfirmPreferences.setSkipConfirmations(this, checked)
        }
        RubyUi.add(body, confirmCard, 8)

        VisualOcrSettings.addTo(body)

        RubyUi.section(body, "Setup", 24)
        val setup = RubyUi.card(this)
        permissionsStatus = RubyUi.text(this, "", 14, RubyUi.secondary)
        RubyUi.add(setup, permissionsStatus)
        permissionsButton = RubyUi.button(this, "Permissions ›", cue = CueEvent.MENU_OPEN)
        RubyUi.add(setup, permissionsButton, 8)
        permissionsButton.setOnClickListener { openPermissions() }
        val walkthrough = RubyUi.button(this, "Setup walkthrough ›", cue = CueEvent.MENU_OPEN)
        RubyUi.add(setup, walkthrough, 8)
        walkthrough.setOnClickListener { startActivity(Intent(this, OnboardingActivity::class.java)) }
        RubyUi.add(body, setup, 8)

        RubyUi.section(body, "Quick Settings", 24)
        val tileCard = RubyUi.card(this)
        RubyUi.add(tileCard, RubyUi.text(this, "Actwire floating control", 16, RubyUi.ink, true))
        RubyUi.add(tileCard, RubyUi.text(this, "Use the Android Quick Settings tile to arm or disable the ruby. It never turns on the microphone.", 13, RubyUi.secondary), 8)
        val addTile = RubyUi.button(this, "Add Quick Settings tile")
        RubyUi.add(tileCard, addTile, 12)
        addTile.setOnClickListener {
            try {
                getSystemService(android.app.StatusBarManager::class.java)?.requestAddTileService(
                    android.content.ComponentName(this, FloatingTileService::class.java), "Actwire",
                    android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_stat_actwire), mainExecutor
                ) { result ->
                    val message = when (result) {
                        android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Actwire tile added."
                        android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "Actwire tile already added."
                        else -> "Tile not added. You can add Actwire from Quick Settings Edit."
                    }
                    android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
                }
            } catch (_: RuntimeException) {
                android.widget.Toast.makeText(this, "Open Quick Settings Edit and add Actwire manually.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        RubyUi.add(tileCard, RubyUi.text(this, "Or swipe down twice, edit your tiles, and add Actwire.", 12, RubyUi.muted), 8)
        RubyUi.add(body, tileCard, 8)

        RubyUi.section(body, "Diagnostics", 24)
        val trace = RubyUi.card(this)
        RubyUi.add(trace, RubyUi.text(this, "Verbose matching trace", 16, RubyUi.ink, true))
        RubyUi.add(trace, RubyUi.text(this, "Opt-in local debug log of spoken selection targets and eligible control names with heuristic scores. May include private chat names. No typed text, audio, screenshots or OCR content. Turning off clears the trace.", 13, RubyUi.secondary), 8)
        val traceSwitch = Switch(this).apply {
            contentDescription = "Verbose matching trace"
            isChecked = Diagnostics.traceEnabled(this@SettingsActivity)
            minHeight = dp(48)
        }
        RubyUi.add(trace, traceSwitch, 8)
        traceSwitch.setOnCheckedChangeListener { _, checked ->
            CueAudio.play(this, CueEvent.UI_TAP)
            Diagnostics.setTraceEnabled(this, checked)
        }
        RubyUi.add(body, trace, 8)
        val timings = RubyUi.button(this, "Performance summary", cue = CueEvent.MENU_OPEN)
        RubyUi.add(body, timings, 12)
        timings.setOnClickListener {
            val summary = Diagnostics.timingReport(this)
            android.app.AlertDialog.Builder(this)
                .setTitle("Command performance")
                .setMessage(summary)
                .setPositiveButton("Done", null)
                .setNeutralButton("Copy numbers") { _, _ ->
                    val clipboard = getSystemService(android.content.ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Actwire timings", summary))
                    Toast.makeText(this, "Redacted summary copied.", Toast.LENGTH_SHORT).show()
                }.show()
        }
        val diagnostic = RubyUi.button(this, "View diagnostic log", cue = CueEvent.MENU_OPEN)
        RubyUi.add(body, diagnostic, 16)
        diagnostic.setOnClickListener { showDiagnostics() }
        setContentView(scroll)
    }
    private fun showDiagnostics() {
        val entries = TextView(this).apply {
            setPadding(dp(16), dp(12), dp(16), dp(12))
            textSize = 13f
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(entries) }
        fun reload() {
            entries.text = "Local events, newest first. Optional matching trace may include spoken selection targets and eligible labels; clear it here or switch it off. No audio, dictation or screenshots.\n\n" +
                Diagnostics.read(this)
            scroll.scrollTo(0, 0)
        }
        reload()
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Diagnostic log")
            .setView(scroll)
            .setPositiveButton("Done", null)
            .setNeutralButton("Refresh", null)
            .setNegativeButton("Clear", null)
            .show()
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener { reload() }
        dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).setOnClickListener {
            Diagnostics.clear(this)
            reload()
        }
    }
    override fun onStart() {
        super.onStart()
        setupObserver = AccessibilitySetup.Observer(this, ::refresh).also { it.start() }
        MediaAttenuationStatus.observe(mediaObserver)
    }
    override fun onResume() { super.onResume(); refresh() }
    override fun onStop() {
        setupObserver?.stop()
        setupObserver = null
        MediaAttenuationStatus.forget(mediaObserver)
        super.onStop()
    }
    private fun openPermissions() { startActivity(Intent(this, PermissionsActivity::class.java)) }
    private fun refresh() {
        if (!::permissionsStatus.isInitialized) return
        val required = RequiredPermissions.count(this)
        val voice = AccessibilitySetup.state(this)
        permissionsStatus.text = "Permissions $required / ${RequiredPermissions.total}  ·  Voice actions ${voice.title}"
        permissionsStatus.setTextColor(if (required == RequiredPermissions.total) RubyUi.positive else RubyUi.warning)
        permissionsButton.text = if (required == RequiredPermissions.total) "Manage permissions ›" else "Complete permissions ›"
        mediaStatus.text = MediaAttenuationStatus.text
    }
    private fun dp(value: Int) = RubyUi.dp(this, value)
}
