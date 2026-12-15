package com.ourmusic.foundation

import org.junit.Assert.*
import org.junit.Test

class SourceOrderingTest {
    private fun track(id:String,source:String,codec:String,depth:Int=0,rate:Int=0,bitrate:Int=0,album:String="Album",length:Long=180000,mb:String="")=
        LibraryRecording(id,source,source,"Song","Artist",album,length,SourceAudioQuality(codec,depth,rate,bitrate),mb)

    @Test fun losslessFirstRegardlessOfReplyOrder(){
        val lossy=track("1","first","aac",bitrate=320000)
        val flac=track("2","second","flac",16,44100,900000)
        assertEquals("2",SourceOrdering.rank(listOf(lossy,flac),listOf("first","second"),true).first().mediaId)
    }
    @Test fun qualityTieUsesUserOrder(){
        val a=track("1","first","flac",16,44100,900000)
        val b=track("2","second","flac",16,44100,900000)
        assertEquals("2",SourceOrdering.rank(listOf(a,b),listOf("second","first"),true).first().mediaId)
    }
    @Test fun sourcePriorityMode(){
        val a=track("1","first","aac",bitrate=320000)
        val b=track("2","second","flac",24,96000,1400000)
        assertEquals("1",SourceOrdering.rank(listOf(b,a),listOf("first","second"),false).first().mediaId)
    }
    @Test fun onlyEquivalentRecordingsGrouped(){
        val a=track("1","a","aac")
        val b=track("2","b","flac")
        val c=track("3","b","flac",album="Live")
        val d=track("4","b","flac",length=190000)
        val groups=SourceOrdering.group(listOf(a,b,c,d),listOf("a","b"),true)
        assertEquals(3,groups.size)
        assertEquals("2",groups.first().preferred.mediaId)
        assertEquals(2,groups.first().versions.size)
    }
    @Test fun providerIdConflictPreventsFallback(){
        assertFalse(SourceOrdering.sameRecording(track("1","a","flac",mb="id1"),track("2","b","flac",mb="id2")))
    }
    @Test fun missingDurationPreventsFallback(){
        assertFalse(SourceOrdering.sameRecording(track("1","a","flac",length=0),track("2","b","flac")))
    }
}
