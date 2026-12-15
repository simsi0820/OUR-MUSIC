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
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.widget.FrameLayout
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.Alignment
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import android.content.ComponentName
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.core.content.ContextCompat
import com.google.common.util.concurrent.ListenableFuture
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.music.laya.data.model.Song
import com.music.laya.data.matchesSearch
import com.music.laya.data.sortedForLibrary
import com.music.laya.data.settings.LocalMusicSort
import com.music.laya.ui.components.SearchField
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private lateinit var glassNav: GlassNavView
    private fun px(dp: Int)=(dp*resources.displayMetrics.density+.5f).toInt()
    private var player by mutableStateOf<MediaController?>(null)
    private lateinit var connection: ListenableFuture<MediaController>
    private val favorites = mutableStateListOf<String>()
    private var expanded by mutableStateOf(false)
    private var queueOpen by mutableStateOf(false)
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
        loadSongs()
        favorites.addAll(getSharedPreferences("library", MODE_PRIVATE).getStringSet("favorites", emptySet()) ?: emptySet())
        connection = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        connection.addListener({
            if(isDestroyed) return@addListener
            try {
                val c=connection.get()
                player=c
                now=songs.firstOrNull { it.videoId==c.currentMediaItem?.mediaId }
                playing=c.isPlaying
                c.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(value: Boolean) { playing = value }
                    override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                        now = songs.firstOrNull { it.videoId == item?.mediaId }
                    }
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) { note = "재생 실패: " + error.errorCodeName }
                })
            } catch (_: Exception) { note="재생 서비스 연결 실패" }
        },ContextCompat.getMainExecutor(this))
        val frame=FrameLayout(this)
        val host=ComposeView(this)
        frame.addView(host,FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT))
        glassNav=GlassNavView(this).apply { backdropHost=host }
        val navParams=FrameLayout.LayoutParams(px(440),px(76),Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin=px(8) }
        frame.addView(glassNav,navParams)
        frame.addOnLayoutChangeListener { _,left,_,right,_,_,_,_,_ ->
            val w=(right-left-px(32)).coerceAtLeast(1).coerceAtMost(px(440))
            if(navParams.width!=w){navParams.width=w;glassNav.layoutParams=navParams}
        }
        ViewCompat.setOnApplyWindowInsetsListener(glassNav) { _,insets ->
            val bottom=insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom+px(8)
            if(navParams.bottomMargin!=bottom){navParams.bottomMargin=bottom;glassNav.layoutParams=navParams}
            insets
        }
        setContentView(frame)
        host.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Screen() } }
        ViewCompat.requestApplyInsets(glassNav)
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
        val c=player ?: run { note="재생 서비스 연결 중"; return }
        c.setMediaItems(list.map { MediaItem.Builder().setMediaId(it.videoId).setUri(Uri.parse(it.videoId))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(it.title).setArtist(it.artist).setAlbumTitle(it.albumName).build()).build() },selected,0)
        c.prepare(); c.play()
    }
    @Composable private fun Screen() {
        var tab by remember { mutableIntStateOf(0) }
        var query by remember { mutableStateOf("") }
        var artistFilter by remember { mutableStateOf<String?>(null) }
        var sort by remember { mutableStateOf(LocalMusicSort.TITLE_ASC) }
        var favoriteOnly by remember { mutableStateOf(false) }
        val full=expanded && now!=null
        SideEffect {
            glassNav.visibility=if(full) View.GONE else View.VISIBLE
            glassNav.onSelect={index->tab=index}
            glassNav.select(tab)
        }
        if(full){ FullPlayer(); return }

        val sorted = songs.toList().sortedForLibrary(sort)
        val shown = when(tab) {
            1 -> sorted.filter { it.matchesSearch(query) }
            2 -> sorted.filter { (artistFilter == null || it.artist == artistFilter) && (!favoriteOnly || favorites.contains(it.videoId)) }
            else -> sorted
        }
        Scaffold { inset ->
            Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(top=inset.calculateTopPadding()).padding(horizontal=16.dp)) {
                Text("OUR MUSIC",style=MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(12.dp))
                if(tab==1) SearchField(query=query,onQueryChange={query=it},onSubmit={})
                else if(tab==0) { Text("빠른 재생",style=MaterialTheme.typography.titleMedium); Row { Button(onClick={picker.launch(arrayOf("audio/*"))}) { Text("음악 가져오기") }; TextButton(onClick={playList(sorted.shuffled(),0)}) { Text("셔플") } } }
                else { Row { TextButton(onClick={artistFilter=null;favoriteOnly=false}) { Text("모든 곡") }; TextButton(onClick={favoriteOnly=!favoriteOnly}) { Text(if(favoriteOnly)"♥ 좋아요" else "♡ 좋아요") }; TextButton(onClick={sort=if(sort==LocalMusicSort.TITLE_ASC) LocalMusicSort.DATE_ADDED else LocalMusicSort.TITLE_ASC}) { Text(if(sort==LocalMusicSort.TITLE_ASC)"제목순" else "최근순") }; TextButton(onClick={picker.launch(arrayOf("audio/*"))}) { Text("추가") } }; if(artistFilter!=null)Text(artistFilter!!) }
                if(note.isNotEmpty())Text(note,color=MaterialTheme.colorScheme.error)
                if(tab==2 && artistFilter==null) {
                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        sorted.map { it.artist }.distinct().take(3).forEach { artist -> TextButton(onClick={artistFilter=artist}) { Text(artist,maxLines=1) } }
                    }
                }
                Spacer(Modifier.height(10.dp))
                LazyColumn(contentPadding=PaddingValues(bottom=if(now!=null)180.dp else 110.dp)) {
                    items(shown,key={it.videoId}) { song ->
                        ListItem(headlineContent={Text(song.title)},supportingContent={Text(song.artist+" · "+(song.albumName ?: ""))},trailingContent={TextButton(onClick={toggleFavorite(song)}){Text(if(favorites.contains(song.videoId))"♥" else "♡")}},modifier=Modifier.clickable{playList(shown,shown.indexOf(song))})
                    }
                }
            }
                now?.let { song ->
                    Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom=86.dp,start=16.dp,end=16.dp).widthIn(max=440.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xe62b2a33)).padding(12.dp),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable{expanded=true}) { Text(song.title,maxLines=1); Text(song.artist,style=MaterialTheme.typography.bodySmall,maxLines=1) }
                        TextButton(onClick={player?.seekToPreviousMediaItem()}) { Text("⏮") }
                        TextButton(onClick={player?.let{if(it.isPlaying)it.pause() else it.play()}}) { Text(if(playing)"Ⅱ" else "▶") }
                        TextButton(onClick={player?.seekToNextMediaItem()}) { Text("⏭") }
                    }
                }
            }
        }
    }
    private fun toggleFavorite(song:Song) {
        if(favorites.contains(song.videoId)) favorites.remove(song.videoId) else favorites.add(song.videoId)
        getSharedPreferences("library",MODE_PRIVATE).edit().putStringSet("favorites",favorites.toSet()).apply()
    }
    @Composable private fun FullPlayer(){
        val song=now ?: return
        val c=player ?: return
        var position by remember { mutableLongStateOf(0L) }
        var duration by remember { mutableLongStateOf(0L) }
        var sliding by remember { mutableStateOf(false) }
        var shuffle by remember { mutableStateOf(c.shuffleModeEnabled) }
        var repeat by remember { mutableIntStateOf(c.repeatMode) }
        var speed by remember { mutableFloatStateOf(c.playbackParameters.speed) }
        var volume by remember { mutableFloatStateOf(c.volume) }
        val cover by produceState<Bitmap?>(null,song.videoId){
            value=withContext(Dispatchers.IO){
                try{
                    val reader=MediaMetadataRetriever()
                    try{reader.setDataSource(this@MainActivity,Uri.parse(song.videoId));reader.embeddedPicture?.let { BitmapFactory.decodeByteArray(it,0,it.size) }}finally{reader.release()}
                }catch(_:Exception){null}
            }
        }
        LaunchedEffect(c,song.videoId){
            while(true){ duration=c.duration.coerceAtLeast(0L);if(!sliding)position=c.currentPosition.coerceAtLeast(0L);delay(250) }
        }
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xff37303d),Color(0xff16151c),Color(0xff0c0c11)))).systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                TextButton(onClick={expanded=false}){Text("⌄ 닫기")}
                Text("NOW PLAYING",Modifier.weight(1f))
                TextButton(onClick={toggleFavorite(song)}){Text(if(favorites.contains(song.videoId))"♥" else "♡")}
            }
            Spacer(Modifier.height(20.dp))
            Box(Modifier.widthIn(max=420.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(22.dp)).background(Color(0xff34323e)),contentAlignment=Alignment.Center){
                val image=cover
                if(image!=null)Image(image.asImageBitmap(),contentDescription="앨범 아트",modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                else Text("♫",style=MaterialTheme.typography.displayLarge)
            }
            Spacer(Modifier.height(24.dp));Text(song.title,style=MaterialTheme.typography.headlineSmall);Text(song.artist,style=MaterialTheme.typography.bodyLarge)
            Slider(value=if(duration>0)(position.toFloat()/duration.toFloat()).coerceIn(0f,1f) else 0f,onValueChange={sliding=true;position=(it*duration).toLong()},onValueChangeFinished={c.seekTo(position);sliding=false},enabled=duration>0)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(clock(position));Text(clock(duration))}
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                TextButton(onClick={shuffle=!shuffle;c.shuffleModeEnabled=shuffle}){Text(if(shuffle)"셔플 켬" else "셔플")}
                TextButton(onClick={c.seekToPreviousMediaItem()}){Text("⏮")}
                Button(onClick={if(c.isPlaying)c.pause() else c.play()}){Text(if(playing)"Ⅱ" else "▶")}
                TextButton(onClick={c.seekToNextMediaItem()}){Text("⏭")}
                TextButton(onClick={repeat=(repeat+1)%3;c.repeatMode=repeat}){Text(listOf("반복 끔","한 곡","전체")[repeat])}
            }
            Text("음량");Slider(value=volume,onValueChange={volume=it;c.volume=it})
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                TextButton(onClick={speed=if(speed>=2f).5f else speed+.25f;c.playbackParameters=PlaybackParameters(speed)}){Text("속도 ${speed}x")}
                TextButton(onClick={queueOpen=true}){Text("대기열")}
            }
        }
        if(queueOpen)AlertDialog(onDismissRequest={queueOpen=false},title={Text("재생 대기열")},text={
            LazyColumn(Modifier.heightIn(max=400.dp)){
                items(c.mediaItemCount){i->
                    val item=c.getMediaItemAt(i)
                    ListItem(headlineContent={Text(item.mediaMetadata.title?.toString() ?: "음악")},modifier=Modifier.clickable{c.seekToDefaultPosition(i);c.play();queueOpen=false})
                }
            }
        },confirmButton={TextButton(onClick={queueOpen=false}){Text("닫기")}})
    }
    private fun clock(ms:Long):String { val sec=ms/1000;return "%d:%02d".format(sec/60,sec%60) }
    override fun onDestroy(){if(::connection.isInitialized)MediaController.releaseFuture(connection);super.onDestroy()}
}
