package com.ourmusic.player;

import android.content.Context;
import android.net.Uri;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.common.audio.AudioProcessor;

/** Owns native playback configuration and source admission, separate from UI. */
@UnstableApi
final class NativePlaybackEngine {
    static ExoPlayer create(Context context) {
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
            .setBufferDurationsMs(20000, 50000, 1500, 3500)
            .build();
        boolean studio = StudioAudioSettings.enabled(context);
        StudioDspProcessor processor=studio?new StudioDspProcessor(context):null;
        DefaultRenderersFactory renderers = studio ? new DefaultRenderersFactory(context) {
            @Override protected AudioSink buildAudioSink(Context c, boolean floatOutput, boolean playbackParams) {
                return new DefaultAudioSink.Builder(c)
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(playbackParams)
                    .setAudioProcessors(new AudioProcessor[]{processor})
                    .build();
            }
        } : new DefaultRenderersFactory(context).setEnableAudioFloatOutput(true);
        ExoPlayer player = new ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(StreamingNetworkEngine.create(context))
            .setLoadControl(loadControl)
            .build();
        player.setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true);
        player.setTrackSelectionParameters(player.getTrackSelectionParameters()
            .buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build());
        if(processor!=null)player.addListener(new Player.Listener(){
            @Override public void onTracksChanged(Tracks tracks){processor.setReplayGain(ReplayGainEngine.fromTracks(tracks));}
            @Override public void onMediaItemTransition(MediaItem item,int reason){processor.setReplayGain(ReplayGainEngine.fromTracks(player.getCurrentTracks()));}
        });
        player.setHandleAudioBecomingNoisy(true);
        player.setWakeMode(C.WAKE_MODE_LOCAL);
        return player;
    }

    static MediaItem resolve(MediaItem item) {
        Uri uri = item.requestMetadata.mediaUri;
        if (uri == null) uri = Uri.parse(item.mediaId);
        String scheme = uri.getScheme();
        boolean allowed = "content".equals(scheme)
            || ("asset".equals(scheme) && "asset:///our-demo.flac".equals(uri.toString()))
            || ("https".equals(scheme) && "upload.wikimedia.org".equals(uri.getHost())
                && uri.getUserInfo() == null && uri.getPort() == -1)
            || MusicEngine.acceptsPublicStream(uri);
        if (!allowed) throw new IllegalArgumentException("Unsupported audio source");
        return item.buildUpon().setUri(uri).build();
    }
    private NativePlaybackEngine() {}
}
