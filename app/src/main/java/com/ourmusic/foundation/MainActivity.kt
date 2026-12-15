package com.ourmusic.foundation

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.media.MediaMetadataRetriever
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.Alignment
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.music.laya.data.model.Song
import com.music.laya.data.matchesSearch
import com.music.laya.data.sortedForLibrary
import com.music.laya.data.settings.LocalMusicSort
import com.music.laya.ui.components.SearchField
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private lateinit var player: ExoPlayer
    private val songs = mutableStateListOf<Song>()
    private var now by mutableStateOf<Song?>(null)
    private var playing by mutableStateOf(false)
    private var note by mutableStateOf("")
    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri ->
            if (songs.any { it.videoId == uri.toString() }) return@forEach
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            catch (_: Exception) { note = "일부 파일은 다시 선택해야 할 수 있습니다." }
            songs.add(readSong(uri))
        }
        saveSongs()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        player = ExoPlayer.Builder(this).build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(value: Boolean) { playing = value }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                now = songs.firstOrNull { it.videoId == item?.mediaId }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { note = "재생 실패: " + error.errorCodeName }
        })
        loadSongs()
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Screen() } }
    }
    private fun readSong(uri: Uri): Song {
        var title = uri.lastPathSegment ?: "음악"
        var artist = "알 수 없는 아티스트"
        var album: String? = null
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) title = it.getString(0) ?: title
            }
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(this, uri)
                title = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: title
                artist = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: artist
                album = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            } finally { reader.release() }
        } catch (_: Exception) {}
        return Song(uri.toString(), title, artist, album, System.currentTimeMillis()/1000)
    }
    private fun saveSongs() {
        val a = JSONArray()
        songs.forEach { a.put(JSONObject().put("uri",it.videoId).put("title",it.title).put("artist",it.artist).put("album",it.albumName ?: "").put("added",it.localDateAddedSeconds ?: 0)) }
        getSharedPreferences("library", MODE_PRIVATE).edit().putString("songs",a.toString()).apply()
    }
    private fun loadSongs() {
        try {
            val a=JSONArray(getSharedPreferences("library",MODE_PRIVATE).getString("songs","[]") ?: "[]")
            for (i in 0 until a.length()) { val o=a.getJSONObject(i); songs.add(Song(o.getString("uri"),o.getString("title"),o.getString("artist"),o.optString("album").ifBlank { null },o.optLong("added"))) }
        } catch (_: Exception) {}
    }
    private fun playList(list: List<Song>, selected: Int) {
        if (list.isEmpty()) return
        player.setMediaItems(list.map { MediaItem.Builder().setMediaId(it.videoId).setUri(Uri.parse(it.videoId)).build() },selected,0)
        player.prepare(); player.play()
    }
    @Composable private fun Screen() {
        var tab by remember { mutableIntStateOf(0) }
        var query by remember { mutableStateOf("") }
        var artistFilter by remember { mutableStateOf<String?>(null) }
        val sorted = songs.toList().sortedForLibrary(LocalMusicSort.TITLE_ASC)
        val shown = when(tab) {
            1 -> sorted.filter { it.matchesSearch(query) }
            2 -> sorted.filter { artistFilter == null || it.artist == artistFilter }
            else -> sorted
        }
        Scaffold(bottomBar = {
            Column {
                now?.let { song ->
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) { Text(song.title,maxLines=1); Text(song.artist,style=MaterialTheme.typography.bodySmall,maxLines=1) }
                        TextButton(onClick={player.seekToPreviousMediaItem()}) { Text("이전") }
                        TextButton(onClick={if(player.isPlaying)player.pause() else player.play()}) { Text(if(playing)"일시정지" else "재생") }
                        TextButton(onClick={player.seekToNextMediaItem()}) { Text("다음") }
                    }
                }
                Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=16.dp,vertical=8.dp), contentAlignment=Alignment.Center) {
                    AndroidView(
                        modifier=Modifier.widthIn(max=440.dp).fillMaxWidth().height(76.dp),
                        factory={ context -> GlassNavView(context) },
                        update={ view -> view.onSelect={ index -> tab=index };view.select(tab) }
                    )
                }
            }
        }) { inset ->
            Column(Modifier.fillMaxSize().padding(inset).padding(16.dp)) {
                Text("OUR MUSIC",style=MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(12.dp))
                if(tab==1) SearchField(query=query,onQueryChange={query=it},onSubmit={})
                else if(tab==0) { Text("Kotlin 기반 프리뷰",style=MaterialTheme.typography.titleMedium); Button(onClick={picker.launch(arrayOf("audio/*"))}) { Text("음악 가져오기") } }
                else { Row { TextButton(onClick={artistFilter=null}) { Text("모든 곡") }; TextButton(onClick={picker.launch(arrayOf("audio/*"))}) { Text("추가") } }; if(artistFilter!=null)Text(artistFilter!!) }
                if(note.isNotEmpty())Text(note,color=MaterialTheme.colorScheme.error)
                if(tab==2 && artistFilter==null) {
                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        sorted.map { it.artist }.distinct().take(3).forEach { artist -> TextButton(onClick={artistFilter=artist}) { Text(artist,maxLines=1) } }
                    }
                }
                Spacer(Modifier.height(10.dp))
                LazyColumn {
                    items(shown,key={it.videoId}) { song ->
                        ListItem(headlineContent={Text(song.title)},supportingContent={Text(song.artist+" · "+(song.albumName ?: ""))},modifier=Modifier.clickable{playList(shown,shown.indexOf(song))})
                    }
                }
            }
        }
    }
    override fun onDestroy(){player.release();super.onDestroy()}
}
