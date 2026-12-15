package com.ourmusic.player;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;

/** Experimental opt-in overlap between two local tracks. Main player owns media session. */
@UnstableApi
final class LocalCrossfadeEngine implements Player.Listener {
    private static final String PREF = "our_crossfade";
    private final Context context;
    private final ExoPlayer main;
    private final SharedPreferences prefs;
    private final Handler handler;
    private ExoPlayer next;
    private int from = -1, to = -1;
    private String nextId;
    private float originalVolume = 1f;
    private boolean mixing, handoff, closed;
    private long handoffAt;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (closed) return;
            try { tick(); } catch (RuntimeException e) { reset(); }
            if (!closed) handler.postDelayed(this, 80);
        }
    };

    LocalCrossfadeEngine(Context context, ExoPlayer main) {
        this.context = context.getApplicationContext();
        this.main = main;
        prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        handler = new Handler(main.getApplicationLooper());
        main.addListener(this);
        handler.post(poll);
    }

    private static boolean local(MediaItem item) {
        return item != null && item.localConfiguration != null
            && "content".equals(item.localConfiguration.uri.getScheme());
    }

    private void tick() {
        int duration = prefs.getInt("seconds", 0) * 1000;
        if (duration <= 0 || !main.getPlayWhenReady()
            || main.getPlaybackSuppressionReason() != Player.PLAYBACK_SUPPRESSION_REASON_NONE
            || main.getRepeatMode() == Player.REPEAT_MODE_ONE
            || main.getPlaybackParameters().speed != 1f) {
            reset(); return;
        }
        if (handoff) {
            if (main.getCurrentMediaItemIndex() != to || next == null) { reset(); return; }
            if (main.isPlaying()) {
                long elapsed = android.os.SystemClock.elapsedRealtime() - handoffAt;
                float t = Math.min(1f, elapsed / 320f);
                main.setVolume(originalVolume * t);
                next.setVolume(originalVolume * (1f - t));
                if (t >= 1f) reset();
            } else if (android.os.SystemClock.elapsedRealtime() - handoffAt > 1500) {
                reset();
            }
            return;
        }
        if (!main.isPlaying()) { reset(); return; }
        int current = main.getCurrentMediaItemIndex(), target = main.getNextMediaItemIndex();
        long total = main.getDuration(), remaining = total - main.getCurrentPosition();
        if (target == C.INDEX_UNSET || target == current || total == C.TIME_UNSET ||
            total < duration * 2L || remaining > duration + 2500L ||
            !local(main.getCurrentMediaItem()) || !local(main.getMediaItemAt(target))) {
            reset(); return;
        }
        MediaItem item = main.getMediaItemAt(target);
        if (next != null && (from != current || to != target || !item.mediaId.equals(nextId))) reset();
        if (next == null) {
            from = current; to = target; nextId = item.mediaId;
            originalVolume = main.getVolume();
            next = NativePlaybackEngine.create(context);
            next.setAudioAttributes(main.getAudioAttributes(), false);
            next.setVolume(0f);
            next.setMediaItem(item);
            next.prepare();
        }
        if (next.getPlayerError() != null) { reset(); return; }
        if (remaining <= duration && next.getPlaybackState() == Player.STATE_READY) {
            if (!mixing && remaining < 500) { reset(); return; }
            if (!mixing) { mixing = true; next.play(); }
            if (next.getPlaybackState() != Player.STATE_READY) { reset(); return; }
            float t = Math.max(0f, Math.min(1f, 1f - remaining / (float)duration));
            main.setVolume(originalVolume * (1f - t));
            next.setVolume(originalVolume * t);
        }
    }

    @Override public void onPositionDiscontinuity(Player.PositionInfo oldPosition,
            Player.PositionInfo newPosition, int reason) {
        if (handoff && reason == Player.DISCONTINUITY_REASON_SEEK) return;
        if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && mixing && next != null
            && newPosition.mediaItemIndex == to && main.getCurrentMediaItem() != null
            && nextId.equals(main.getCurrentMediaItem().mediaId)) {
            handoff = true;
            handoffAt = android.os.SystemClock.elapsedRealtime();
            main.setVolume(0f);
            next.setVolume(originalVolume);
            main.seekTo(next.getCurrentPosition());
        } else reset();
    }

    @Override public void onPlayWhenReadyChanged(boolean ready, int reason) {
        if (!ready) reset();
    }
    @Override public void onPlaybackSuppressionReasonChanged(int reason) {
        if (reason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) reset();
    }
    @Override public void onPlayerError(PlaybackException error) { reset(); }

    private void reset() {
        if (mixing || handoff) main.setVolume(originalVolume);
        mixing = false; handoff = false; from = -1; to = -1; nextId = null;
        if (next != null) { next.release(); next = null; }
    }

    void release() {
        closed = true; handler.removeCallbacks(poll); main.removeListener(this); reset();
    }

    static void showSettings(Context context) {
        SharedPreferences p = context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        String[] labels = {"끄기", "3초", "5초", "8초"};
        int[] durations = {0, 3, 5, 8};
        int selected = 0;
        for (int i=0; i<durations.length; i++) if (durations[i]==p.getInt("seconds",0)) selected=i;
        new AlertDialog.Builder(context).setTitle("실험실 · 기기 음악 크로스페이드")
            .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                p.edit().putInt("seconds", durations[which]).apply(); dialog.dismiss();
            }).setNegativeButton("닫기", null).show();
    }
}
