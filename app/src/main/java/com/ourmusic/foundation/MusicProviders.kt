package com.ourmusic.foundation

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class ProviderStore(context:Context) {
    private val prefs=context.getSharedPreferences("streaming_services_v33",Context.MODE_PRIVATE)
    init {
        if(!prefs.getBoolean("migrated",false)){
            val old=context.getSharedPreferences("provider_v3",Context.MODE_PRIVATE)
            val key=old.getString("youtubeKey","").orEmpty()
            prefs.edit().putString("youtubeKey",key).putBoolean("migrated",true).apply()
            // Remove unused legacy connection credentials; keep the user's local audio files and library.
            context.deleteSharedPreferences("provider_v3")
            context.deleteSharedPreferences("owned_sources")
        }
    }
    var config by mutableStateOf(loadConfig())
        private set
    var youtubeKey by mutableStateOf(prefs.getString("youtubeKey","").orEmpty())
        private set
    val status=mutableStateMapOf<SourceProvider,String>()
    private fun loadConfig():ProviderConfig=runCatching{
        ProviderConfig(SourceProvider.valueOf(prefs.getString("provider","YOUTUBE")!!),
            prefs.getString("enabled","YOUTUBE")!!.split(",").map{SourceProvider.valueOf(it)},
            prefs.getBoolean("qualityFirst",true),prefs.getInt("timeoutMs",10000),prefs.getInt("retries",1)).validated()
    }.getOrDefault(ProviderConfig())
    fun save(next:ProviderConfig,key:String=youtubeKey){
        val v=next.validated()
        require(key.isBlank() || key.matches(Regex("[A-Za-z0-9_-]{10,200}"))){"YouTube API 키를 확인하세요."}
        prefs.edit().putString("provider",v.provider.name).putString("enabled",v.enabled.joinToString(","){it.name})
            .putBoolean("qualityFirst",v.qualityFirst).putInt("timeoutMs",v.timeoutMs).putInt("retries",v.retries).putString("youtubeKey",key).apply()
        config=v;youtubeKey=key;status.clear()
    }
}

class ProviderHttp {
    private class Terminal(message: String): IOException(message)
    suspend fun json(uri: Uri, config: ProviderConfig, headers: Map<String,String> = emptyMap()): JSONObject {
        var failure: IOException? = null
        repeat(config.retries+1) { attempt ->
            try {
                return withContext(Dispatchers.IO) {
                    require(uri.scheme=="https" && uri.host!=null && uri.userInfo==null)
                    val c=URL(uri.toString()).openConnection() as HttpURLConnection
                    c.connectTimeout=config.timeoutMs; c.readTimeout=config.timeoutMs
                    c.instanceFollowRedirects=false
                    headers.forEach { (k,v) -> c.setRequestProperty(k,v) }
                    c.setRequestProperty("Accept","application/json")
                    try {
                        when(val code=c.responseCode) {
                            200 -> JSONObject(c.inputStream.use { ProviderConfigCodec.readLimited(it,2_000_000) }.toString(Charsets.UTF_8))
                            401,403 -> throw Terminal("인증 또는 서비스 권한 오류 ($code)")
                            429 -> throw Terminal("서비스 호출 한도 초과")
                            in 500..599 -> throw IOException("서버 오류 ($code)")
                            else -> throw Terminal("연결 실패 ($code)")
                        }
                    } finally { c.disconnect() }
                }
            } catch(e:Terminal) { throw e }
            catch(e:IOException) { failure=e; if(attempt<config.retries) delay(500L*(attempt+1)) }
        }
        throw failure ?: IOException("연결 실패")
    }
}


enum class CatalogKind(val title:String){TRACK("곡 · 동영상"),ARTIST("채널"),PLAYLIST("플레이리스트")}
data class CatalogItem(val id:String,val title:String,val subtitle:String,val provider:SourceProvider,val kind:CatalogKind,val thumbnail:String?=null)

data class ModuleCapabilities(val catalogSearch:Boolean,val accountLink:Boolean,val nativePlayback:Boolean)

// Modules implement service-approved catalog and playback capabilities. Settings enable registered modules.
interface StreamingModule {
    val provider:SourceProvider
    val capabilities:ModuleCapabilities
    fun openHome():String
    fun openItem(item:CatalogItem):String? = null
}
interface SearchableStreamingModule:StreamingModule {
    suspend fun search(query:String,kind:CatalogKind):List<CatalogItem>
    suspend fun check()
}

private class OfficialServiceModule(override val provider:SourceProvider,private val homepage:String):StreamingModule {
    override val capabilities=ModuleCapabilities(false,provider==SourceProvider.TIDAL,false)
    override fun openHome()=homepage
}

private class YouTubeMusicModule:StreamingModule {
    override val provider=SourceProvider.YOUTUBE
    override val capabilities=ModuleCapabilities(false,false,false)
    override fun openHome()=YouTubeBrowserUrls.HOME
}

class ProviderRegistry(private val store:ProviderStore){
    private val modules=listOf<StreamingModule>(
        YouTubeMusicModule(),
        OfficialServiceModule(SourceProvider.TIDAL,"https://listen.tidal.com/"),
        OfficialServiceModule(SourceProvider.QOBUZ,"https://play.qobuz.com/"),
        OfficialServiceModule(SourceProvider.SPOTIFY,"https://open.spotify.com/")
    ).associateBy{it.provider}
    fun module(provider:SourceProvider):StreamingModule=modules.getValue(provider)
    private suspend fun <T> request(provider:SourceProvider,block:suspend (SearchableStreamingModule)->T):T {
        val m=module(provider) as? SearchableStreamingModule ?: error("이 서비스는 공식 앱에서 열 수 있습니다.")
        store.status[provider]="연결 중"
        try{return block(m).also{store.status[provider]="API 연결됨"}}
        catch(e:CancellationException){throw e}
        catch(e:Exception){store.status[provider]="연결 실패";throw e}
    }
    suspend fun search(provider:SourceProvider,query:String,kind:CatalogKind)=request(provider){it.search(query,kind)}
    suspend fun check(provider:SourceProvider)=request(provider){it.check()}
}
