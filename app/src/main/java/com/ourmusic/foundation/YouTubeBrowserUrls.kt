package com.ourmusic.foundation

import java.net.URI
import java.net.URLEncoder

/** Only the provider's official HTTPS pages are launched. No stream extraction. */
object YouTubeBrowserUrls {
    const val HOME="https://music.youtube.com/"
    fun search(query:String):String {
        val clean=query.trim().take(300)
        return if(clean.isBlank()) HOME else HOME+"search?q="+URLEncoder.encode(clean,"UTF-8")
    }
    fun isOfficial(raw:String):Boolean=runCatching {
        val url=URI(raw)
        url.scheme=="https" && url.host in setOf("music.youtube.com","www.youtube.com") &&
            url.port==-1 && url.rawUserInfo==null && url.rawFragment==null
    }.getOrDefault(false)
}
