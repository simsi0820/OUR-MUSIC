package com.ourmusic.foundation

import android.net.Uri
import com.music.laya.data.model.Song
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class JamendoTrack(val song:Song,val image:String,val license:String,val page:String)
object JamendoCatalog {
    fun isStream(value:String):Boolean {
        val u=Uri.parse(value)
        val host=u.host ?: return false
        return u.scheme=="https" && (host=="jamendo.com" || host.endsWith(".jamendo.com")) && u.userInfo==null
    }
    fun tracks(key:String,query:String):List<JamendoTrack> {
        require(key.matches(Regex("[A-Za-z0-9_-]{4,100}"))){"Client ID를 확인하세요."}
        val builder=Uri.parse("https://api.jamendo.com/v3.0/tracks/").buildUpon()
            .appendQueryParameter("client_id",key).appendQueryParameter("format","json")
            .appendQueryParameter("limit","30").appendQueryParameter("type","single albumtrack")
            .appendQueryParameter("imagesize","300").appendQueryParameter("audioformat","mp32")
        if(query.isBlank())builder.appendQueryParameter("order","popularity_week") else builder.appendQueryParameter("search",query)
        val connection=URL(builder.build().toString()).openConnection() as HttpURLConnection
        connection.connectTimeout=10000;connection.readTimeout=12000;connection.instanceFollowRedirects=false
        try {
            if(connection.responseCode!=200)error("Jamendo 서버 오류: "+connection.responseCode)
            val bytes=connection.inputStream.use { it.readNBytesCompat(2_000_000) }
            val json=JSONObject(bytes.toString(Charsets.UTF_8))
            if(json.getJSONObject("headers").optString("status")!="success")error("Jamendo API 연결 실패 · Client ID 또는 사용 권한 확인")
            val results=json.getJSONArray("results")
            return (0 until results.length()).mapNotNull { i ->
                val o=results.getJSONObject(i);val audio=o.optString("audio");val id=o.optString("id")
                if(!isStream(audio)||!id.matches(Regex("[0-9]+")))return@mapNotNull null
                val license=Uri.parse(o.optString("license_ccurl")).path?.removePrefix("/licenses/")?.trim('/') ?: "CC"
                val image=o.optString("image").takeIf{isStream(it)} ?: ""
                JamendoTrack(Song(audio,o.optString("name","음악"),o.optString("artist_name",""),o.optString("album_name").ifBlank{null}),image,license,"https://www.jamendo.com/track/"+id)
            }.distinctBy{it.song.videoId}
        }finally{connection.disconnect()}
    }
    private fun java.io.InputStream.readNBytesCompat(max:Int):ByteArray {
        val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
        while(true){val n=read(buffer);if(n<0)break;if(out.size()+n>max)error("응답이 너무 큽니다.");out.write(buffer,0,n)}
        return out.toByteArray()
    }
}
