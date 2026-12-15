package com.ourmusic.foundation

import android.app.PendingIntent
import android.content.Intent
import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.Equalizer
import android.media.audiofx.PresetReverb
import androidx.media3.common.AuxEffectInfo
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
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
    private var reverb:PresetReverb?=null
    private var engine:ExoPlayer?=null
    private var sessionId=0
    private lateinit var audioPrefs:SharedPreferences
    private val eqChange=SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if(key=="eq" || key?.startsWith("eq_b")==true)updateEq() else if(key=="reverb" || key=="reverb_level")updateReverb() }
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
                    "CUSTOM"->{val centers=listOf(60,250,1000,4000,12000);val nearest=centers.indices.minByOrNull { kotlin.math.abs(kotlin.math.ln((freq.coerceAtLeast(1).toDouble())/centers[it])) } ?: 0; audioPrefs.getInt("eq_b"+nearest,0).coerceIn(-6,6)*100}
                    else->0
                }
                eq.setBandLevel(i.toShort(),gain.coerceIn(range[0].toInt(),range[1].toInt()).toShort())
            }
            eq.enabled=true
        }catch(_:Exception){equalizer?.release();equalizer=null}
    }
    private fun updateReverb() {
        val p=engine ?: return
        try{p.setAuxEffectInfo(AuxEffectInfo(0,0f))}catch(_:Exception){}
        reverb?.release();reverb=null
        val kind=audioPrefs.getString("reverb","OFF")
        if(kind=="OFF")return
        try{
            val r=PresetReverb(0,0);reverb=r
            r.preset=when(kind){"ROOM"->PresetReverb.PRESET_MEDIUMROOM;"HALL"->PresetReverb.PRESET_LARGEHALL;"PLATE"->PresetReverb.PRESET_PLATE;else->PresetReverb.PRESET_NONE}
            r.enabled=true
            p.setAuxEffectInfo(AuxEffectInfo(r.id,audioPrefs.getFloat("reverb_level",.25f).coerceIn(0f,.65f)))
        }catch(_:Exception){reverb?.release();reverb=null;try{p.setAuxEffectInfo(AuxEffectInfo(0,0f))}catch(_:Exception){}}
    }
    private fun resolvePersonal(item:MediaItem,includeCurrent:Boolean):MediaItem? {
        val store=PersonalSourceStore(this)
        val extras=Bundle(item.mediaMetadata.extras ?: Bundle())
        val alternates=if(store.fallback)extras.getStringArrayList("own_fallback").orEmpty().filter{it.startsWith("owned:")}.distinct().take(8) else emptyList()
        val candidates=(if(includeCurrent)listOf(item.mediaId) else emptyList())+alternates.filter{it!=item.mediaId}
        for(id in candidates){
            val uri=store.stream(id) ?: continue
            val profileId=id.split(':').getOrNull(1)
            extras.putString("own_source",store.profiles.firstOrNull{it.id==profileId}?.name ?: "개인 서버")
            extras.putStringArrayList("own_fallback",ArrayList(candidates.dropWhile{it!=id}.drop(1)))
            return item.buildUpon().setMediaId(id).setUri(uri)
                .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build()).build()
        }
        return null
    }
    override fun onCreate() {
        super.onCreate()
        audioPrefs=getSharedPreferences("audio_v3",Context.MODE_PRIVATE)
        audioPrefs.registerOnSharedPreferenceChangeListener(eqChange)
        val player = ExoPlayer.Builder(this).build()
        engine=player
        player.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        player.setHandleAudioBecomingNoisy(true)
        player.addListener(object:Player.Listener {
            override fun onPlayerError(error:PlaybackException) {
                val item=player.currentMediaItem ?: return
                if(!item.mediaId.startsWith("owned:"))return
                val next=resolvePersonal(item,false) ?: return
                val index=player.currentMediaItemIndex
                val position=player.currentPosition.coerceAtLeast(0L)
                val resume=player.playWhenReady
                Handler(player.applicationLooper).post {
                    if(engine!==player || player.currentMediaItem?.mediaId!=item.mediaId || index !in 0 until player.mediaItemCount)return@post
                    try{player.replaceMediaItem(index,next);player.seekTo(index,position);player.prepare();player.playWhenReady=resume}catch(_:Exception){}
                }
            }
        })
        player.addAnalyticsListener(object:AnalyticsListener {
            override fun onAudioSessionIdChanged(eventTime:AnalyticsListener.EventTime,audioSessionId:Int) {
                sessionId=audioSessionId;updateEq()
            }
        })
        sessionId=player.audioSessionId
        updateEq()
        updateReverb()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(object:MediaSession.Callback {
            override fun onAddMediaItems(mediaSession:MediaSession,controller:MediaSession.ControllerInfo,mediaItems:List<MediaItem>):ListenableFuture<List<MediaItem>> {
                val store=ProviderStore(this@PlaybackService)
                val valid=mediaItems.mapNotNull { item ->
                    val id=item.mediaId
                    if(id.startsWith("owned:"))return@mapNotNull resolvePersonal(item,true)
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
        reverb?.release();reverb=null;engine=null
        session?.let { it.player.release(); it.release() }
        session = null
        super.onDestroy()
    }
}
