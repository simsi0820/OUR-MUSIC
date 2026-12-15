package com.ourmusic.player;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.audiofx.Equalizer;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.common.util.UnstableApi;

/** Device-backed, opt-in EQ. Never changes the system media volume. */
@UnstableApi
final class AudioQualityEngine implements AnalyticsListener, SharedPreferences.OnSharedPreferenceChangeListener {
    private static final String PREF = "our_audio_quality";
    private static final String KEY = "eq_profile";
    private static final String[] LABELS = {"원음 · 효과 끄기", "따뜻한 저음", "보컬 선명도", "밸런스"};
    private final SharedPreferences preferences;
    private final ExoPlayer player;
    private Equalizer eq;
    private int sessionId;

    AudioQualityEngine(Context context, ExoPlayer player) {
        this.player = player;
        preferences = context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        preferences.registerOnSharedPreferenceChangeListener(this);
        player.addAnalyticsListener(this);
        sessionId = player.getAudioSessionId();
        apply();
    }

    @Override public void onAudioSessionIdChanged(AnalyticsListener.EventTime time, int id) {
        if (sessionId != id) {
            sessionId = id;
            apply();
        }
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (KEY.equals(key)) apply();
    }

    private void releaseEffect() {
        if (eq != null) {
            try { eq.setEnabled(false); } catch (RuntimeException ignored) {}
            try { eq.release(); } catch (RuntimeException ignored) {}
            eq = null;
        }
    }

    private void apply() {
        releaseEffect();
        int profile = preferences.getInt(KEY, 0);
        if (profile < 1 || profile >= LABELS.length || sessionId <= 0) return;
        try {
            eq = new Equalizer(0, sessionId);
            short[] range = eq.getBandLevelRange();
            for (short i = 0; i < eq.getNumberOfBands(); i++) {
                int hz = eq.getCenterFreq(i) / 1000;
                // Attenuation only: preserve headroom, no automatic loudness boost.
                int level = 0;
                if (profile == 1) level = hz < 250 ? 0 : hz < 2000 ? -200 : -300;
                if (profile == 2) level = hz < 250 ? -400 : hz < 4000 ? 0 : -200;
                if (profile == 3) level = hz < 160 || hz > 6000 ? 0 : -150;
                eq.setBandLevel(i, (short)Math.max(range[0], Math.min(range[1], level)));
            }
            eq.setEnabled(true);
        } catch (RuntimeException e) { releaseEffect(); }
    }

    void release() {
        preferences.unregisterOnSharedPreferenceChangeListener(this);
        player.removeAnalyticsListener(this);
        releaseEffect();
    }

    static void showSettings(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        int selected = Math.max(0, Math.min(LABELS.length - 1, prefs.getInt(KEY, 0)));
        new AlertDialog.Builder(context).setTitle("오디오 엔진 · 이퀄라이저")
            .setSingleChoiceItems(LABELS, selected, (dialog, which) -> {
                prefs.edit().putInt(KEY, which).apply();
                dialog.dismiss();
            })
            .setNegativeButton("닫기", null).show();
    }
}
