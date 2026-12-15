package com.ourmusic.foundation

import java.net.URI
import java.net.URLDecoder
import org.junit.Assert.*
import org.junit.Test

class YouTubeBrowserUrlsTest {
    @Test fun searchUsesOfficialHostAndEncodedQuery() {
        val url=YouTubeBrowserUrls.search(" 한글 음악 & jazz?")
        val parsed=URI(url)
        assertEquals("music.youtube.com",parsed.host)
        assertEquals("/search",parsed.path)
        assertEquals("q=한글 음악 & jazz?",URLDecoder.decode(parsed.rawQuery,"UTF-8"))
        assertEquals(YouTubeBrowserUrls.HOME,YouTubeBrowserUrls.search("  "))
        assertTrue(YouTubeBrowserUrls.isOfficial(url))
    }
    @Test fun rejectsNonOfficialNavigationTargets() {
        assertTrue(YouTubeBrowserUrls.isOfficial("https://music.youtube.com/watch?v=abcdefghijk"))
        assertTrue(YouTubeBrowserUrls.isOfficial("https://www.youtube.com/playlist?list=abc"))
        listOf("http://music.youtube.com/","https://music.youtube.com.evil.example/","https://music.youtube.com@evil.example/",
            "https://evil.example@music.youtube.com/","https://music.youtube.com:444/","javascript:alert(1)","https://music.youtube.com/#fragment")
            .forEach{assertFalse(it,YouTubeBrowserUrls.isOfficial(it))}
    }
}
