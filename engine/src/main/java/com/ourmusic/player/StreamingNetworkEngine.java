package com.ourmusic.player;

import android.content.Context;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;

/** Network configuration for streams provided by authorized music sources. */
@UnstableApi
final class StreamingNetworkEngine {
    static DefaultMediaSourceFactory create(Context context) {
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
            .setUserAgent("OUR MUSIC/2.0")
            .setConnectTimeoutMs(12000)
            .setReadTimeoutMs(25000)
            .setAllowCrossProtocolRedirects(false);
        return new DefaultMediaSourceFactory(new DefaultDataSource.Factory(context, http))
            .setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy(3));
    }
    private StreamingNetworkEngine() {}
}
