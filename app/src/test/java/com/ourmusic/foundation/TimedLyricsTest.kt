package com.ourmusic.foundation

import org.junit.Assert.*
import org.junit.Test

class TimedLyricsTest {
    @Test fun lineAndWordTiming(){
        val lines=TimedLyrics.parse("[00:01.50]<00:01.50>one <00:01.90>two\n[00:04]three")
        assertEquals(2,lines.size)
        assertEquals(1500L,lines[0].timeMs)
        assertEquals(1900L,lines[0].words[1].timeMs)
        assertEquals("one two",lines[0].text)
        assertEquals(-1,TimedLyrics.active(lines,500))
        assertEquals(0,TimedLyrics.active(lines,2100))
        assertEquals(1,TimedLyrics.active(lines,4000))
    }
    @Test fun offsetAndRepeatedLines(){
        val lines=TimedLyrics.parse("[offset:50]\n[00:01][00:03]sample")
        assertEquals(listOf(1050L,3050L),lines.map{it.timeMs})
    }
    @Test fun ignoresMetadata(){assertTrue(TimedLyrics.parse("[ar:test]\nplain").isEmpty())}
}
