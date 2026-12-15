package com.ourmusic.foundation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent

/** Rendering, account cookies, playback and access rules belong to the browser/provider. */
object YouTubeBrowser {
    fun open(context:Context,raw:String):Boolean {
        if(!YouTubeBrowserUrls.isOfficial(raw))return false
        val uri=Uri.parse(raw)
        val customPackage=runCatching { CustomTabsClient.getPackageName(context,null) }.getOrNull()
        if(customPackage!=null) {
            val tab=CustomTabsIntent.Builder().setShowTitle(true).build()
            tab.intent.setPackage(customPackage)
            if(runCatching { tab.launchUrl(context,uri) }.isSuccess)return true
        }
        // Pick a browser handling a generic HTTPS URL rather than the music app's deep link.
        val probe=Intent(Intent.ACTION_VIEW,Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE)
        val packages=context.packageManager.queryIntentActivities(probe,PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.packageName }.distinct()
        val preferred=context.packageManager.resolveActivity(probe,PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        val ordered=listOfNotNull(preferred?.takeIf{it in packages})+packages.filter{it!=preferred}
        val intents=ordered.map{Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(it)}
        if(intents.isEmpty())return false
        return runCatching {
            if(intents.size==1 || (preferred!=null && preferred in packages))context.startActivity(intents.first())
            else context.startActivity(Intent.createChooser(intents.first(),"브라우저 선택")
                .putExtra(Intent.EXTRA_INITIAL_INTENTS,intents.drop(1).toTypedArray()))
        }.isSuccess
    }
}
