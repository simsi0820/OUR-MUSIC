package com.ourmusic.foundation

import java.net.URI
import java.security.MessageDigest

object TidalOAuthPolicy {
    const val AUTHORIZATION="https://login.tidal.com/authorize"
    const val TOKEN="https://auth.tidal.com/v1/oauth2/token"
    const val REDIRECT="com.ourmusic.foundation.tidal://oauth/callback"
    const val SCOPE="user.read"
    const val MAX_PENDING_MS=10*60*1000L
    fun validClient(id:String)=id.matches(Regex("[A-Za-z0-9._-]{8,128}"))
    fun validPending(expectedClient:String?,actualClient:String?,expectedState:String?,actualState:String?,created:Long,now:Long):Boolean {
        if(expectedClient.isNullOrBlank() || expectedClient!=actualClient || expectedState.isNullOrBlank() || actualState.isNullOrBlank())return false
        if(created<=0 || now<created || now-created>MAX_PENDING_MS)return false
        return MessageDigest.isEqual(expectedState.toByteArray(Charsets.UTF_8),actualState.toByteArray(Charsets.UTF_8))
    }
    fun validRedirect(raw:String):Boolean=runCatching {
        val u=URI(raw);val expected=URI(REDIRECT)
        u.scheme==expected.scheme && u.host==expected.host && u.path==expected.path && u.port==-1 && u.fragment==null && u.userInfo==null
    }.getOrDefault(false)
}
