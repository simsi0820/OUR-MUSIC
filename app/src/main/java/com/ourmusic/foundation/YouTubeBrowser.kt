package com.ourmusic.foundation

import android.content.Context
import android.net.Uri
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent

/** Only browser-owned official pages. Never use a generic app/deep-link fallback. */
object YouTubeBrowser {
    fun open(context:Context,raw:String):Boolean {
        if(!YouTubeBrowserUrls.isOfficial(raw))return false
        val browser=runCatching { CustomTabsClient.getPackageName(context,null) }.getOrNull()
            ?: return false
        return runCatching {
            val tab=CustomTabsIntent.Builder()
                .setShowTitle(true)
                .setSendToExternalDefaultHandlerEnabled(false)
                .setInstantAppsEnabled(false)
                .build()
            // Explicit browser package. If the browser cannot open, report failure rather than sending to YouTube Music.
            tab.intent.setPackage(browser)
            tab.launchUrl(context,Uri.parse(raw))
        }.isSuccess
    }
}
