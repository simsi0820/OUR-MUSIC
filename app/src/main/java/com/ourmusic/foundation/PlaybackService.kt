package com.ourmusic.foundation

import android.app.PendingIntent
import android.content.Intent
import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.Equalizer
import android.net.Uri
import androidx.media3.common.MediaItem
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var equalizer:Equalizer?=null
    private var sessionId=0
    private lateinit var audioPrefs:SharedPreferences
    private val eqChange=SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if(key=="eq")updateEq() }
    private fun updateEq() {
        equalizer?.release();equalizer=null
        val preset=audioPrefs.getString("eq","OFF")
        if(sessionId<=0 || preset=="OFF")return
        try {
            val eq=Equalizer(0,sessionId);equalizer=eq
            val range=eq.bandLevelRange
            for(i in 0 until eq.numberOfBands.toInt()){
                val freq=eq.getCenterFreq(i.toShort())/1000
                val gain=when(preset){
                    "BASS"->if(freq<250)400 else 0
                    "VOICE"->if(freq in 400..3500)300 else -100
                    "TREBLE"->if(freq>=3000)350 else 0
                    else->0
                }
                eq.setBandLevel(i.toShort(),gain.coerceIn(range[0].toInt(),range[1].toInt()).toShort())
            }
            eq.enabled=true
        }catch(_:Exception){equalizer?.release();equalizer=null}
    }
    override fun onCreate() {
        super.onCreate()
        audioPrefs=getSharedPreferences("audio_v3",Context.MODE_PRIVATE)
        audioPrefs.registerOnSharedPreferenceChangeListener(eqChange)
        val player = ExoPlayer.Builder(this).build()
        player.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        player.setHandleAudioBecomingNoisy(true)
        player.addAnalyticsListener(object:AnalyticsListener {
            override fun onAudioSessionIdChanged(eventTime:AnalyticsListener.EventTime,audioSessionId:Int) {
                sessionId=audioSessionId;updateEq()
            }
        })
        sessionId=player.audioSessionId
        updateEq()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(object:MediaSession.Callback {
            override fun onAddMediaItems(mediaSession:MediaSession,controller:MediaSession.ControllerInfo,mediaItems:List<MediaItem>):ListenableFuture<List<MediaItem>> {
                val store=ProviderStore(this@PlaybackService)
                val valid=mediaItems.mapNotNull { item ->
                    val id=item.mediaId
                    val uri=when {
                        id.startsWith("content://")->Uri.parse(id)
                        id.startsWith("jellyfin:")->store.stream(id.removePrefix("jellyfin:"))
                        else->null
                    }
                    uri?.let {item.buildUpon().setUri(it).build()}
                }
                return Futures.immediateFuture(valid)
            }
        }).build()
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
    override fun onDestroy() {
        audioPrefs.unregisterOnSharedPreferenceChangeListener(eqChange)
        equalizer?.release();equalizer=null
        session?.let { it.player.release(); it.release() }
        session = null
        super.onDestroy()
    }
}
