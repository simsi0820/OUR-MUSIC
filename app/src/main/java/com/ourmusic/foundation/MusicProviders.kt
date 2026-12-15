package com.ourmusic.foundation

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class ProviderStore(context: Context) {
    private val prefs = context.getSharedPreferences("provider_v3", Context.MODE_PRIVATE)
    var config by mutableStateOf(loadConfig())
        private set
    var youtubeKey by mutableStateOf(prefs.getString("youtubeKey","").orEmpty())
        private set
    var jellyfinToken by mutableStateOf(prefs.getString("jellyfinToken","").orEmpty())
        private set
    val status = mutableStateMapOf<SourceProvider,String>()
    private fun loadConfig() = runCatching {
        ProviderConfig(SourceProvider.valueOf(prefs.getString("provider","YOUTUBE")!!),
            prefs.getString("server","").orEmpty(), prefs.getInt("timeoutMs",10000), prefs.getInt("retries",1)).validated()
    }.getOrDefault(ProviderConfig())
    fun save(next: ProviderConfig, key: String = youtubeKey, token: String = jellyfinToken) {
        val v = next.validated()
        require(key.isBlank() || key.matches(Regex("[A-Za-z0-9_-]{10,200}"))) { "YouTube API 키를 확인하세요." }
        require(token.isBlank() || token.matches(Regex("[A-Za-z0-9_-]{8,200}"))) { "Jellyfin 토큰을 확인하세요." }
        // Never send a credential to a newly imported host.
        val safeToken = if (v.server != config.server && token == jellyfinToken) "" else token
        prefs.edit().putString("provider",v.provider.name).putString("server",v.server)
            .putInt("timeoutMs",v.timeoutMs).putInt("retries",v.retries)
            .putString("youtubeKey",key).putString("jellyfinToken",safeToken).apply()
        config=v; youtubeKey=key; jellyfinToken=safeToken; status.clear()
    }
    fun stream(id: String): Uri? {
        val server = config.server
        if (server.isBlank() || jellyfinToken.isBlank() || !id.matches(Regex("[a-fA-F0-9]{32}"))) return null
        return Uri.parse(server).buildUpon().appendPath("Audio").appendPath(id).appendPath("stream")
            .appendQueryParameter("static","true").appendQueryParameter("api_key",jellyfinToken).build()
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

enum class CatalogKind(val title:String) { TRACK("곡"), ALBUM("앨범"), ARTIST("아티스트"), PLAYLIST("플레이리스트") }
data class CatalogItem(val id:String,val title:String,val subtitle:String,val provider:SourceProvider,val kind:CatalogKind,val album:String?=null)

interface MusicProvider {
    val id: SourceProvider
    suspend fun search(query:String, kind:CatalogKind):List<CatalogItem>
    suspend fun children(item:CatalogItem):List<CatalogItem>
    suspend fun check()
}

private class YouTubeProvider(private val store:ProviderStore, private val http:ProviderHttp): MusicProvider {
    override val id=SourceProvider.YOUTUBE
    private fun endpoint(path:String):Uri.Builder {
        require(store.youtubeKey.isNotBlank()) { "YouTube Data API 키를 설정하세요." }
        return Uri.parse("https://www.googleapis.com/youtube/v3/$path").buildUpon().appendQueryParameter("key",store.youtubeKey)
    }
    override suspend fun check() {
        http.json(endpoint("videoCategories").appendQueryParameter("part","snippet").appendQueryParameter("regionCode","KR").build(),store.config)
    }
    override suspend fun search(query:String,kind:CatalogKind):List<CatalogItem> {
        if(query.isBlank())return emptyList()
        require(kind!=CatalogKind.ALBUM) { "YouTube Data API는 음원 앨범 검색을 제공하지 않습니다." }
        val type=when(kind){CatalogKind.TRACK->"video";CatalogKind.ARTIST->"channel";else->"playlist"}
        val b=endpoint("search").appendQueryParameter("part","snippet").appendQueryParameter("type",type)
            .appendQueryParameter("q",query).appendQueryParameter("safeSearch","strict").appendQueryParameter("maxResults","25")
        if(kind==CatalogKind.TRACK)b.appendQueryParameter("videoCategoryId","10")
        val items=http.json(b.build(),store.config).getJSONArray("items")
        return (0 until items.length()).mapNotNull { i ->
            val obj=items.optJSONObject(i) ?: return@mapNotNull null
            val code=obj.optJSONObject("id")?.optString(type+"Id").orEmpty()
            if(!code.matches(Regex("[A-Za-z0-9_-]{1,100}")))return@mapNotNull null
            val snippet=obj.optJSONObject("snippet") ?: return@mapNotNull null
            CatalogItem(code,snippet.optString("title"),snippet.optString("channelTitle"),id,kind)
        }
    }
    override suspend fun children(item:CatalogItem):List<CatalogItem> = emptyList() // Open the official channel/playlist directly.
}

private class JellyfinProvider(private val store:ProviderStore,private val http:ProviderHttp):MusicProvider {
    override val id=SourceProvider.JELLYFIN
    private fun endpoint(path:String):Uri.Builder {
        require(store.config.server.isNotBlank() && store.jellyfinToken.isNotBlank()) { "Jellyfin 서버와 승인된 연결 토큰을 설정하세요." }
        return Uri.parse(store.config.server).buildUpon().appendEncodedPath(path)
    }
    private suspend fun items(b:Uri.Builder):List<CatalogItem> {
        val json=http.json(b.build(),store.config,mapOf("X-Emby-Token" to store.jellyfinToken))
        val a=json.getJSONArray("Items")
        return (0 until a.length()).mapNotNull { i ->
            val o=a.optJSONObject(i) ?: return@mapNotNull null
            val code=o.optString("Id")
            if(!code.matches(Regex("[a-fA-F0-9]{32}")))return@mapNotNull null
            val kind=when(o.optString("Type")) {
                "Audio"->CatalogKind.TRACK; "MusicAlbum"->CatalogKind.ALBUM
                "MusicArtist"->CatalogKind.ARTIST; "Playlist"->CatalogKind.PLAYLIST; else->return@mapNotNull null
            }
            CatalogItem(code,o.optString("Name"),o.optJSONArray("Artists")?.optString(0).orEmpty().ifBlank { o.optString("AlbumArtist") },id,kind,o.optString("Album").ifBlank{null})
        }
    }
    override suspend fun check() {
        items(endpoint("Items").appendQueryParameter("Recursive","true").appendQueryParameter("IncludeItemTypes","Audio").appendQueryParameter("Limit","1"))
    }
    override suspend fun search(query:String,kind:CatalogKind):List<CatalogItem> {
        val type=when(kind){CatalogKind.TRACK->"Audio";CatalogKind.ALBUM->"MusicAlbum";CatalogKind.ARTIST->"MusicArtist";CatalogKind.PLAYLIST->"Playlist"}
        val b=endpoint("Items").appendQueryParameter("Recursive","true").appendQueryParameter("IncludeItemTypes",type).appendQueryParameter("Limit","50")
        if(query.isNotBlank())b.appendQueryParameter("SearchTerm",query)
        return items(b)
    }
    override suspend fun children(item:CatalogItem):List<CatalogItem> {
        require(item.id.matches(Regex("[a-fA-F0-9]{32}")))
        val b=endpoint("Items").appendQueryParameter("Recursive","true").appendQueryParameter("IncludeItemTypes","Audio").appendQueryParameter("Limit","100")
        if(item.kind==CatalogKind.ARTIST)b.appendQueryParameter("ArtistIds",item.id)
        else b.appendQueryParameter("ParentId",item.id)
        return items(b)
    }
}

class ProviderRegistry(private val store:ProviderStore) {
    private val http=ProviderHttp()
    private val providers=listOf(YouTubeProvider(store,http),JellyfinProvider(store,http)).associateBy { it.id }
    private suspend fun <T> request(id:SourceProvider,block:suspend (MusicProvider)->T):T {
        store.status[id]="연결 중"
        try { return block(providers.getValue(id)).also { store.status[id]="연결됨" } }
        catch(e:CancellationException) { throw e }
        catch(e:Exception) { store.status[id]="연결 실패"; throw e }
    }
    suspend fun search(id:SourceProvider,query:String,kind:CatalogKind)=request(id){it.search(query,kind)}
    suspend fun children(item:CatalogItem)=request(item.provider){it.children(item)}
    suspend fun check(id:SourceProvider)=request(id){it.check()}
}
