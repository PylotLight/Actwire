package com.pylotlight.actwire.probe;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.voice.VoiceInteractionService;
import android.service.voice.VoiceInteractionSession;
import android.service.voice.VoiceInteractionSessionService;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** Standalone routing experiment. All components run on the same main looper. */
public final class Probe extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final String EVENTS = "events";
    private TextView status;
    private TextView events;

    private static SharedPreferences history(Context context) {
        return context.getSharedPreferences("routing", MODE_PRIVATE);
    }

    private static void record(Context context, String event) {
        SharedPreferences log = history(context);
        String time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss.SSS"));
        StringBuilder lines = new StringBuilder(time).append("  ").append(event);
        String[] previous = log.getString(EVENTS, "").split("\n");
        for (int i = 0; i < Math.min(39, previous.length); i++) {
            if (!previous[i].isEmpty()) lines.append('\n').append(previous[i]);
        }
        log.edit().putString(EVENTS, lines.toString()).apply();
    }

    public static final class Assistant extends VoiceInteractionService {
        @Override public void onReady() {
            super.onReady();
            setDisabledShowContext(VoiceInteractionSession.SHOW_WITH_ASSIST |
                VoiceInteractionSession.SHOW_WITH_SCREENSHOT);
            record(this, "Service ready");
        }
        @Override public void onShowSessionFailed(Bundle args) {
            record(this, "Session failed to open");
        }
        @Override public void onShutdown() {
            record(this, "Service shutdown");
            super.onShutdown();
        }
    }

    public static final class Sessions extends VoiceInteractionSessionService {
        @Override public VoiceInteractionSession onNewSession(Bundle args) {
            return new VoiceInteractionSession(this) {
                private final Handler timer = new Handler(Looper.getMainLooper());
                private final Runnable close = this::hide;

                @Override public void onShow(Bundle args, int flags) {
                    super.onShow(args, flags);
                    record(getContext(), "INVOKED  flags 0x" + Integer.toHexString(flags));
                    TextView receipt = new TextView(getContext());
                    receipt.setText("Actwire received assistant request");
                    receipt.setTextSize(18);
                    receipt.setTextColor(0xffffffff);
                    receipt.setBackgroundColor(0xff26212a);
                    receipt.setPadding(40, 40, 40, 40);
                    setContentView(receipt);
                    timer.removeCallbacks(close);
                    timer.postDelayed(close, 1500);
                }

                @Override public void onHide() {
                    timer.removeCallbacks(close);
                    record(getContext(), "Hidden");
                    super.onHide();
                }

                @Override public void onDestroy() {
                    timer.removeCallbacks(close);
                    super.onDestroy();
                }
            };
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        body.setPadding(pad, pad, pad, pad);
        scroll.addView(body);
        status = new TextView(this);
        status.setTextSize(21);
        body.addView(status);
        TextView guide = new TextView(this);
        guide.setText("Parked test only. Note your current assistant before switching. " +
            "Try the phone gesture first, then each car button separately. Look for a new INVOKED line. " +
            "No microphone or audio playback. Restore your assistant when finished.");
        guide.setPadding(0, pad, 0, pad);
        body.addView(guide);
        RoleManager roles = getSystemService(RoleManager.class);
        if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
            Button choose = new Button(this);
            choose.setText("Try as phone assistant");
            choose.setOnClickListener(v -> {
                if (!roles.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                    startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT), 1);
                } else {
                    refresh();
                }
            });
            body.addView(choose);
        }
        Button settings = new Button(this);
        settings.setText("Default app settings");
        settings.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "Search Settings for Digital assistant app", Toast.LENGTH_LONG).show();
            }
        });
        body.addView(settings);
        Button clear = new Button(this);
        clear.setText("Clear events");
        clear.setOnClickListener(v -> history(this).edit().remove(EVENTS).apply());
        body.addView(clear);
        events = new TextView(this);
        events.setTextIsSelectable(true);
        events.setTextSize(16);
        body.addView(events);
        setContentView(scroll);
    }

    private void refresh() {
        boolean active = VoiceInteractionService.isActiveService(this, new ComponentName(this, Assistant.class));
        status.setText(active ? "Actwire Assist Probe selected" : "Actwire Assist Probe inactive");
        events.setText(history(this).getString(EVENTS, "Waiting for events…"));
    }

    @Override public void onResume() {
        super.onResume();
        history(this).registerOnSharedPreferenceChangeListener(this);
        refresh();
    }

    @Override public void onPause() {
        history(this).unregisterOnSharedPreferenceChangeListener(this);
        super.onPause();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        refresh();
    }
}
