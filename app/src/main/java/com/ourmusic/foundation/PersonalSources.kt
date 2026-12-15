package com.ourmusic.foundation

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class PersonalProfile(val id:String,val name:String,val server:String,val token:String)
data class PersonalAccess(val uri:Uri,val token:String)

class PersonalSourceStore(context:Context) {
    private val prefs=context.getSharedPreferences("owned_sources",Context.MODE_PRIVATE)
    val profiles=mutableStateListOf<PersonalProfile>()
    val status=mutableStateMapOf<String,String>()
    var qualityFirst by mutableStateOf(prefs.getBoolean("qualityFirst",true))
        private set
    var fallback by mutableStateOf(prefs.getBoolean("fallback",true))
        private set
    init {
        runCatching {
            val a=JSONArray(prefs.getString("profiles","[]"))
            for(i in 0 until a.length()){
                val o=a.getJSONObject(i); val id=o.getString("id")
                if(id.matches(Regex("[a-f0-9]{32}")))profiles.add(PersonalProfile(id,o.getString("name"),o.getString("server"),o.getString("token")))
            }
        }
    }
    private fun persist() {
        val a=JSONArray()
        profiles.forEach { p->a.put(JSONObject().put("id",p.id).put("name",p.name).put("server",p.server).put("token",p.token)) }
        prefs.edit().putString("profiles",a.toString()).putBoolean("qualityFirst",qualityFirst).putBoolean("fallback",fallback).apply()
    }
    fun options(quality:Boolean=qualityFirst,failover:Boolean=fallback){qualityFirst=quality;fallback=failover;persist()}
    fun add(name:String,server:String,token:String) {
        require(profiles.size<8){"최대 8개 서버를 등록할 수 있습니다."}
        require(name.trim().length in 1..40){"서버 이름을 확인하세요."}
        val base=ProviderConfig(server=server).validated().server
        require(base.isNotBlank()){"HTTPS 서버 주소가 필요합니다."}
        require(token.matches(Regex("[A-Za-z0-9_-]{8,200}"))){"사용 권한이 있는 접속 토큰을 확인하세요."}
        profiles.add(PersonalProfile(UUID.randomUUID().toString().replace("-",""),name.trim(),base,token))
        persist()
    }
    fun renew(id:String,token:String){
        require(token.matches(Regex("[A-Za-z0-9_-]{8,200}"))){"새 토큰을 확인하세요."}
        val index=profiles.indexOfFirst{it.id==id};require(index>=0)
        profiles[index]=profiles[index].copy(token=token);status.remove(id);persist()
    }
    fun remove(id:String){profiles.removeAll{it.id==id};status.remove(id);persist()}
    fun move(id:String,step:Int){
        val i=profiles.indexOfFirst{it.id==id};val j=i+step
        if(i<0 || j !in profiles.indices)return
        val value=profiles.removeAt(i);profiles.add(j,value);persist()
    }
    fun access(mediaId:String,download:Boolean=false):PersonalAccess? {
        val parts=mediaId.split(':')
        if(parts.size!=3 || parts[0]!="owned" || !parts[1].matches(Regex("[a-f0-9]{32}")) || !parts[2].matches(Regex("[a-fA-F0-9]{32}")))return null
        val p=profiles.firstOrNull{it.id==parts[1]} ?: return null
        val u=Uri.parse(p.server).buildUpon()
        if(download)u.appendPath("Items").appendPath(parts[2]).appendPath("Download")
        else u.appendPath("Audio").appendPath(parts[2]).appendPath("stream").appendQueryParameter("static","true")
        return PersonalAccess(u.build(),p.token)
    }
    fun stream(mediaId:String):Uri?=access(mediaId)?.let{it.uri.buildUpon().appendQueryParameter("api_key",it.token).build()}
}

interface PersonalAudioSource {
    val profile:PersonalProfile
    suspend fun test()
    suspend fun search(query:String):List<LibraryRecording>
}

private class JellyfinLibrarySource(override val profile:PersonalProfile,private val network:ProviderHttp):PersonalAudioSource {
    private val config=ProviderConfig(server=profile.server,timeoutMs=4000,retries=0).validated()
    private fun endpoint(query:String,limit:String):Uri {
        val b=Uri.parse(profile.server).buildUpon().appendPath("Items").appendQueryParameter("Recursive","true")
            .appendQueryParameter("IncludeItemTypes","Audio").appendQueryParameter("Limit",limit)
            .appendQueryParameter("Fields","MediaStreams,ProviderIds")
        if(query.isNotBlank())b.appendQueryParameter("SearchTerm",query)
        return b.build()
    }
    private suspend fun fetch(query:String,limit:String)=network.json(endpoint(query,limit),config,mapOf("X-Emby-Token" to profile.token)).getJSONArray("Items")
    override suspend fun test(){fetch("","1")}
    override suspend fun search(query:String):List<LibraryRecording> {
        val items=fetch(query,"50")
        return (0 until items.length()).mapNotNull { i ->
            val o=items.optJSONObject(i) ?: return@mapNotNull null
            val track=o.optString("Id")
            if(o.optString("Type")!="Audio" || !track.matches(Regex("[a-fA-F0-9]{32}")))return@mapNotNull null
            val streams=o.optJSONArray("MediaStreams")
            val audio=streams?.let{a->(0 until a.length()).mapNotNull{a.optJSONObject(it)}.firstOrNull{it.optString("Type")=="Audio"}}
            val quality=SourceAudioQuality(audio?.optString("Codec").orEmpty(),audio?.optInt("BitDepth")?.coerceIn(0,64)?:0,
                audio?.optInt("SampleRate")?.coerceIn(0,768000)?:0,audio?.optInt("BitRate")?.coerceAtLeast(0)?:0)
            LibraryRecording("owned:"+profile.id+":"+track,profile.id,profile.name,o.optString("Name"),
                o.optJSONArray("Artists")?.optString(0).orEmpty().ifBlank{o.optString("AlbumArtist")},o.optString("Album"),
                o.optLong("RunTimeTicks",0).coerceAtLeast(0)/10000,quality,o.optJSONObject("ProviderIds")?.optString("MusicBrainzTrack").orEmpty())
        }
    }
}

class PersonalSourceRegistry(private val store:PersonalSourceStore) {
    private val network=ProviderHttp()
    suspend fun test(profile:PersonalProfile) {
        store.status[profile.id]="확인 중"
        try { withTimeout(7000){JellyfinLibrarySource(profile,network).test()};store.status[profile.id]="연결됨" }
        catch(e:TimeoutCancellationException){store.status[profile.id]="응답 시간 초과"}
        catch(e:CancellationException){throw e}
        catch(e:Exception){store.status[profile.id]=e.message?.takeIf{it.contains("인증")||it.contains("권한")} ?: "연결 실패"}
    }
    suspend fun search(query:String):List<RecordingChoice> = supervisorScope {
        val profiles=store.profiles.toList()
        val results=profiles.map { p->async {
            store.status[p.id]="검색 중"
            try{withTimeout(7000){JellyfinLibrarySource(p,network).search(query)}.also{store.status[p.id]="연결됨"}}
            catch(e:TimeoutCancellationException){store.status[p.id]="응답 시간 초과";emptyList()}
            catch(e:CancellationException){throw e}
            catch(e:Exception){store.status[p.id]=e.message?.takeIf{it.contains("인증")||it.contains("권한")} ?: "연결 실패";emptyList()}
        }}.awaitAll().flatten()
        SourceOrdering.group(results,profiles.map{it.id},store.qualityFirst)
    }
}
