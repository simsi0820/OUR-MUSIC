package com.ourmusic.foundation

import java.util.Locale
import kotlin.math.abs

data class SourceAudioQuality(val codec:String="",val bitDepth:Int=0,val sampleRate:Int=0,val bitrate:Int=0) {
    val lossless: Boolean get() = codec.lowercase(Locale.ROOT) in setOf("flac","alac","wav","ape","wavpack") || codec.lowercase(Locale.ROOT).startsWith("pcm_")
    val known: Boolean get()=codec.isNotBlank()
    fun label():String = listOfNotNull(codec.uppercase(Locale.ROOT).ifBlank{null},if(lossless)"무손실" else null,
        if(bitDepth>0)bitDepth.toString()+" bit" else null,if(sampleRate>0)(sampleRate/1000f).toString()+" kHz" else null,
        if(bitrate>0)(bitrate/1000).toString()+" kbps" else null).joinToString(" · ").ifBlank{"음질 정보 없음"}
}

data class LibraryRecording(
    val mediaId:String,val sourceId:String,val sourceName:String,val title:String,val artist:String,
    val album:String,val durationMs:Long,val quality:SourceAudioQuality,val mbId:String=""
)

data class RecordingChoice(val versions:List<LibraryRecording>) { val preferred get()=versions.first() }

object SourceOrdering {
    private fun norm(s:String)=s.trim().lowercase(Locale.ROOT).replace(Regex("\\s+")," ")
    fun sameRecording(a:LibraryRecording,b:LibraryRecording):Boolean {
        if(a.mediaId==b.mediaId)return true
        if(a.title.isBlank() || a.artist.isBlank() || a.album.isBlank() || a.durationMs<=0 || b.durationMs<=0)return false
        if(a.mbId.isNotBlank() && b.mbId.isNotBlank() && a.mbId!=b.mbId)return false
        return norm(a.title)==norm(b.title) && norm(a.artist)==norm(b.artist) && norm(a.album)==norm(b.album) &&
            abs(a.durationMs-b.durationMs)<=1000
    }
    fun rank(items:List<LibraryRecording>,order:List<String>,qualityFirst:Boolean):List<LibraryRecording> {
        fun priority(r:LibraryRecording)=order.indexOf(r.sourceId).let{if(it<0)Int.MAX_VALUE else it}
        val q=compareByDescending<LibraryRecording>{it.quality.lossless}.thenByDescending{it.quality.known}
            .thenByDescending{if(it.quality.lossless)it.quality.bitDepth else 0}
            .thenByDescending{if(it.quality.lossless)it.quality.sampleRate else 0}
            .thenByDescending{it.quality.bitrate}
        return items.distinctBy{it.mediaId}.sortedWith(if(qualityFirst)q.thenBy{priority(it)} else compareBy<LibraryRecording>{priority(it)}.then(q))
    }
    fun group(items:List<LibraryRecording>,order:List<String>,qualityFirst:Boolean):List<RecordingChoice> {
        val groups=mutableListOf<MutableList<LibraryRecording>>()
        items.distinctBy{it.mediaId}.forEach { r ->
            val match=groups.firstOrNull { group->group.all { sameRecording(it,r) } }
            if(match==null)groups.add(mutableListOf(r)) else match.add(r)
        }
        return groups.map{RecordingChoice(rank(it,order,qualityFirst))}
    }
}
