package com.ourmusic.foundation

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.*
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private class TidalSessionVault(context:Context) {
    private val prefs=context.getSharedPreferences("tidal_oauth_v1",Context.MODE_PRIVATE)
    private val alias="ourmusic.tidal.session.v1"
    private fun key():SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        val existing=ks.getKey(alias,null) as? SecretKey
        if(existing!=null)return existing
        val gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return gen.generateKey()
    }
    fun load():AuthState? {
        val value=prefs.getString("encrypted_session",null) ?: return null
        return try{
            val parts=value.split(".")
            require(parts.size==2)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)))
            AuthState.jsonDeserialize(cipher.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)).toString(Charsets.UTF_8))
        }catch(_:Exception){clear();null}
    }
    fun save(state:AuthState) {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        val ciphertext=cipher.doFinal(state.jsonSerializeString().toByteArray(Charsets.UTF_8))
        val encoded=Base64.encodeToString(cipher.iv,Base64.NO_WRAP)+"."+Base64.encodeToString(ciphertext,Base64.NO_WRAP)
        check(prefs.edit().putString("encrypted_session",encoded).commit()){"암호화 세션 저장 실패"}
    }
    fun clear(){prefs.edit().remove("encrypted_session").commit()}
}

// Public-client OAuth authorization code with PKCE through the system browser.
// The app never accepts copied tokens, passwords, third-party client credentials or streaming URLs.
class TidalAccountManager private constructor(context:Context) {
    private val app=context.applicationContext
    private val prefs=app.getSharedPreferences("tidal_oauth_v1",Context.MODE_PRIVATE)
    private val vault=TidalSessionVault(app)
    private val service=AuthorizationService(app)
    private val endpoints=AuthorizationServiceConfiguration(Uri.parse(TidalOAuthPolicy.AUTHORIZATION),Uri.parse(TidalOAuthPolicy.TOKEN))
    private var session by mutableStateOf(vault.load())
    var clientId by mutableStateOf(prefs.getString("client_id","").orEmpty())
        private set
    var status by mutableStateOf(if(session?.isAuthorized==true)"세션 저장됨 · 확인 전" else "연결 전")
        private set
    var busy by mutableStateOf(false)
        private set

    private fun clearPending(){prefs.edit().remove("pending_state").remove("pending_client").remove("pending_at").commit()}
    private fun markError(message:String){status=message;busy=false}

    fun begin(rawClientId:String):Intent? {
        if(busy)return null
        val id=rawClientId.trim()
        if(!TidalOAuthPolicy.validClient(id)){markError("OUR MUSIC용 등록 Client ID를 확인하세요.");return null}
        return try{
            if(id!=clientId){vault.clear();session=null}
            clientId=id
            val request=AuthorizationRequest.Builder(endpoints,id,ResponseTypeValues.CODE,Uri.parse(TidalOAuthPolicy.REDIRECT))
                .setScope(TidalOAuthPolicy.SCOPE).build()
            check(!request.state.isNullOrBlank() && !request.codeVerifier.isNullOrBlank() && request.codeVerifierChallengeMethod=="S256")
            check(prefs.edit().putString("client_id",id).putString("pending_state",request.state)
                .putString("pending_client",id).putLong("pending_at",System.currentTimeMillis()).commit())
            status="공식 브라우저에서 사용자 인증 대기 중";busy=true
            service.getAuthorizationRequestIntent(request)
        }catch(_:Exception){clearPending();markError("공식 로그인 화면을 시작할 수 없습니다.");null}
    }
    fun launchFailed(){clearPending();markError("공식 브라우저를 열 수 없습니다.")}
    fun complete(data:Intent?) {
        val response=data?.let{runCatching{AuthorizationResponse.fromIntent(it)}.getOrNull()}
        val expectedClient=prefs.getString("pending_client",null)
        val expectedState=prefs.getString("pending_state",null)
        val created=prefs.getLong("pending_at",0)
        if(response==null){
            clearPending();markError("로그인 취소 또는 서비스 인증 실패 · 등록 정보를 확인하세요.");return
        }
        val request=response.request
        val rawRedirect=data?.data
        val valid=TidalOAuthPolicy.validPending(expectedClient,request.clientId,expectedState,response.state,created,System.currentTimeMillis()) &&
            request.clientId==clientId && request.redirectUri.toString()==TidalOAuthPolicy.REDIRECT &&
            request.configuration.authorizationEndpoint.toString()==TidalOAuthPolicy.AUTHORIZATION &&
            request.configuration.tokenEndpoint.toString()==TidalOAuthPolicy.TOKEN &&
            request.codeVerifierChallengeMethod=="S256" && !request.codeVerifier.isNullOrBlank() &&
            !response.authorizationCode.isNullOrBlank() && (rawRedirect==null || TidalOAuthPolicy.validRedirect(rawRedirect.toString()))
        clearPending()
        if(!valid){markError("인증 응답 검증 실패 · 다시 연결하세요.");return}
        busy=true;status="공식 인증 응답 처리 중"
        val next=AuthState(response,null)
        try{
            service.performTokenRequest(response.createTokenExchangeRequest()){token,error->
                if(token==null || error!=null){markError("TIDAL 인증 실패 · Client ID, 리디렉션 및 허용 권한을 확인하세요.");return@performTokenRequest}
                try {
                    next.update(token,null)
                    require(next.isAuthorized)
                    vault.save(next);session=next
                    status="TIDAL 계정 인증 완료 · 재생 권한 미확인";busy=false
                }catch(_:Exception){vault.clear();session=null;markError("보안 세션 저장 실패 · 다시 연결하세요.")}
            }
        }catch(_:Exception){markError("인증 요청을 완료할 수 없습니다.")}
    }
    fun refresh(force:Boolean=false){
        if(busy)return
        val active=session ?: return
        if(force && active.refreshToken.isNullOrBlank()){markError("갱신 토큰이 없습니다 · 공식 로그인으로 다시 연결하세요.");return}
        if(force)active.setNeedsTokenRefresh(true)
        busy=true;status="공식 세션 확인 중"
        try{
            active.performActionWithFreshTokens(service){token,_,error->
                if(error!=null || token.isNullOrBlank()){
                    markError("세션 확인 실패 · 네트워크를 확인하거나 다시 연결하세요.");return@performActionWithFreshTokens
                }
                try{
                    vault.save(active);status="TIDAL 인증 세션 유효 · 재생 권한 미확인";busy=false
                }catch(_:Exception){vault.clear();session=null;markError("보안 세션 저장 실패 · 다시 연결하세요.")}
            }
        }catch(_:Exception){markError("세션 확인 실패 · 다시 연결하세요.")}
    }
    fun disconnect(){
        if(busy)return
        clearPending();vault.clear();session=null
        status="이 기기의 계정 연결 삭제 완료"
    }
    val hasSession:Boolean get()=session!=null
    companion object {
        @Volatile private var instance:TidalAccountManager?=null
        fun get(context:Context):TidalAccountManager=instance ?: synchronized(this){
            instance ?: TidalAccountManager(context).also{instance=it}
        }
    }
}
