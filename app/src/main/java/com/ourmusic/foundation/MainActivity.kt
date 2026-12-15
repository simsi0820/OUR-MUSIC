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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import coil.compose.AsyncImage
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
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.PlayArrow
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
    private lateinit var miniGlass: GlassMiniPlayer
    private val navOrder=listOf(0,3,4,2,1)
    private fun px(dp: Int)=(dp*resources.displayMetrics.density+.5f).toInt()
    private var player by mutableStateOf<MediaController?>(null)
    private lateinit var connection: ListenableFuture<MediaController>
    private val favorites = mutableStateListOf<String>()
    private var expanded by mutableStateOf(false)
    private var queueOpen by mutableStateOf(false)
    private val songs = mutableStateListOf<Song>()
    private val lyricCache=mutableStateMapOf<String,String>()
    private var lyricTarget:String?=null
    private val lyricPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){ uri ->
        val target=lyricTarget
        if(uri!=null && target!=null)try{
            val raw=contentResolver.openInputStream(uri)?.use{ProviderConfigCodec.readLimited(it,262144)}?.toString(Charsets.UTF_8) ?: error("가사 파일 열기 실패")
            require(TimedLyrics.parse(raw).isNotEmpty()){"시간 태그가 있는 LRC 파일이 필요합니다."}
            val key=OfflineLibrary.fileKey(target)
            getSharedPreferences("lyrics_v3",MODE_PRIVATE).edit().putString(key,raw).apply()
            lyricCache[target]=raw;note="동기화 가사 저장 완료"
        }catch(e:Exception){note=e.message ?: "가사 파일 가져오기 실패"}
    }
    private lateinit var providers: ProviderStore
    private lateinit var registry: ProviderRegistry
    private lateinit var personal:PersonalSourceStore
    private lateinit var personalRegistry:PersonalSourceRegistry
    private val networkPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){ uri ->
        if(uri!=null)try {
            val c=contentResolver.openInputStream(uri)?.use { ProviderConfigCodec.decode(it) } ?: error("파일을 열 수 없습니다.")
            providers.save(c);note="공급자 설정 가져오기 완료"
        } catch(e:Exception){note="가져오기 실패: "+(e.message ?: "설정 형식 오류")}
    }
    private val confExport=registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")){ uri -> exportConfig(uri,false) }
    private val zipExport=registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")){ uri -> exportConfig(uri,true) }
    private fun exportConfig(uri:Uri?,zipped:Boolean) {
        if(uri==null)return
        try {
            val out=contentResolver.openOutputStream(uri) ?: error("파일을 열 수 없습니다.")
            out.use { ProviderConfigCodec.encode(providers.config,it,zipped) }
            note="공급자 설정 저장 완료"
        }catch(e:Exception){note="내보내기 실패: "+(e.message ?: "파일 오류")}
    }
    private fun openOfficial(url:String) {
        try { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) }
        catch(_:Exception){note="공식 앱 또는 브라우저를 열 수 없습니다."}
    }
    private fun openCatalog(item:CatalogItem){
        if(item.provider!=SourceProvider.YOUTUBE)return
        val url=when(item.kind){
            CatalogKind.TRACK->"https://www.youtube.com/watch?v="+item.id
            CatalogKind.ARTIST->"https://www.youtube.com/channel/"+item.id
            CatalogKind.PLAYLIST->"https://www.youtube.com/playlist?list="+item.id
            else->return
        }
        openOfficial(url)
    }
    private fun catalogSong(item:CatalogItem)=Song("jellyfin:"+item.id,item.title,item.subtitle,item.album)
    private fun resolvedSong(item:MediaItem?):Song? {
        if(item==null)return null
        return songs.firstOrNull { it.videoId==item.mediaId } ?: Song(item.mediaId,item.mediaMetadata.title?.toString()?:"음악",item.mediaMetadata.artist?.toString()?:"",item.mediaMetadata.albumTitle?.toString())
    }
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
        providers=ProviderStore(applicationContext)
        registry=ProviderRegistry(providers)
        personal=PersonalSourceStore(applicationContext)
        personalRegistry=PersonalSourceRegistry(personal)
        favorites.addAll(getSharedPreferences("library", MODE_PRIVATE).getStringSet("favorites", emptySet()) ?: emptySet())
        connection = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        connection.addListener({
            if(isDestroyed) return@addListener
            try {
                val c=connection.get()
                player=c
                now=resolvedSong(c.currentMediaItem)
                playing=c.isPlaying
                c.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(value: Boolean) { playing = value }
                    override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                        now=resolvedSong(item)
                        if(item?.mediaId?.startsWith("owned:")==true)note="재생 소스: "+(item.mediaMetadata.extras?.getString("own_source") ?: "개인 서버")
                    }
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) { note = "재생 실패: " + error.errorCodeName }
                })
            } catch (_: Exception) { note="재생 서비스 연결 실패" }
        },ContextCompat.getMainExecutor(this))
        val frame=FrameLayout(this)
        val host=ComposeView(this)
        frame.addView(host,FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT))
        glassNav=GlassNavView(this).apply { backdropHost=host }
        miniGlass=GlassMiniPlayer(this).apply { backdropHost=host }
        val navParams=FrameLayout.LayoutParams(px(440),px(66),Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin=px(8) }
        val miniParams=FrameLayout.LayoutParams(px(440),px(57),Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin=px(78) }
        frame.addView(miniGlass,miniParams)
        frame.addView(glassNav,navParams)
        frame.addOnLayoutChangeListener { _,left,_,right,_,_,_,_,_ ->
            val w=(right-left-px(32)).coerceAtLeast(1).coerceAtMost(px(440))
            if(navParams.width!=w){navParams.width=w;glassNav.layoutParams=navParams}
            if(miniParams.width!=w){miniParams.width=w;miniGlass.layoutParams=miniParams}
        }
        ViewCompat.setOnApplyWindowInsetsListener(frame) { _,insets ->
            val bottom=insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom+px(8)
            if(navParams.bottomMargin!=bottom){navParams.bottomMargin=bottom;glassNav.layoutParams=navParams}
            if(miniParams.bottomMargin!=bottom+px(70)){miniParams.bottomMargin=bottom+px(70);miniGlass.layoutParams=miniParams}
            insets
        }
        setContentView(frame)
        host.setContent { MaterialTheme(colorScheme = darkColorScheme(primary=Color(0xff438fff),onPrimary=Color(0xff08192f),background=Color(0xff08090b),surface=Color(0xff15171a),surfaceVariant=Color(0xff25282d),onSurface=Color(0xfff6f7fa))) { Screen() } }
        ViewCompat.requestApplyInsets(frame)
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
    private fun playPersonal(choices:List<RecordingChoice>,selected:Int,version:LibraryRecording?=null){
        if(choices.isEmpty() || selected !in choices.indices)return
        val c=player ?: run {note="재생 서비스 연결 중";return}
        val queue=choices.mapIndexed { i,choice->
            val track=if(i==selected && version!=null && choice.versions.any{it.mediaId==version.mediaId}) version else choice.preferred
            val alternatives=if(personal.fallback)choice.versions.filter{it.mediaId!=track.mediaId}.map{it.mediaId} else emptyList()
            val extras=Bundle().apply{putStringArrayList("own_fallback",ArrayList(alternatives));putString("own_source",track.sourceName)}
            MediaItem.Builder().setMediaId(track.mediaId).setUri(Uri.parse(track.mediaId))
                .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).setAlbumTitle(track.album).setExtras(extras).build()).build()
        }
        c.setMediaItems(queue,selected,0);c.prepare();c.play()
    }
    @Composable private fun Screen() {
        var tab by remember { mutableIntStateOf(0) }
        var query by remember { mutableStateOf("") }
        var artistFilter by remember { mutableStateOf<String?>(null) }
        var sort by remember { mutableStateOf(LocalMusicSort.TITLE_ASC) }
        var favoriteOnly by remember { mutableStateOf(false) }
        var homeFilter by remember { mutableIntStateOf(0) }
        var source by remember { mutableIntStateOf(0) }
        var settings by remember { mutableStateOf(false) }
        var catalogKind by remember { mutableStateOf(CatalogKind.TRACK) }
        var submittedQuery by remember { mutableStateOf("") }
        var searchCount by remember { mutableIntStateOf(0) }
        var group by remember(providers.config.provider) { mutableStateOf<CatalogItem?>(null) }
        var catalog by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
        var catalogMessage by remember { mutableStateOf("") }
        var catalogBusy by remember { mutableStateOf(false) }
        var personalResults by remember { mutableStateOf<List<RecordingChoice>>(emptyList()) }
        var personalBusy by remember { mutableStateOf(false) }
        val personalProfiles=personal.profiles.toList()
        LaunchedEffect(tab,source,searchCount,personalProfiles,personal.qualityFirst){
            if(tab!=1 || source!=2){personalBusy=false;return@LaunchedEffect}
            personalResults=emptyList();personalBusy=true
            try{personalResults=personalRegistry.search(submittedQuery)}finally{personalBusy=false}
        }
        val provider=providers.config.provider
        LaunchedEffect(tab,source,provider,providers.config,providers.youtubeKey,providers.jellyfinToken,catalogKind,searchCount,group) {
            catalog=emptyList();catalogMessage=""
            if(tab!=1 || source!=1)return@LaunchedEffect
            if(provider==SourceProvider.YOUTUBE && submittedQuery.isBlank()){catalogMessage="검색어를 입력하세요.";return@LaunchedEffect}
            if(provider==SourceProvider.YOUTUBE && catalogKind==CatalogKind.ALBUM){catalogKind=CatalogKind.TRACK;return@LaunchedEffect}
            catalogBusy=true
            try {
                catalog=if(group!=null)registry.children(group!!) else registry.search(provider,submittedQuery,catalogKind)
                if(catalog.isEmpty())catalogMessage="검색 결과가 없습니다."
            } catch(e:CancellationException){throw e}
            catch(e:Exception){catalogMessage=e.message ?: "음원 연결 실패"}
            finally{catalogBusy=false}
        }
        val full=expanded && now!=null
        SideEffect {
            glassNav.visibility=if(full) View.GONE else View.VISIBLE
            glassNav.onSelect={index->tab=navOrder[index]}
            glassNav.select(navOrder.indexOf(tab).coerceAtLeast(0))
            miniGlass.visibility=if(full) View.GONE else View.VISIBLE
            miniGlass.onOpen={if(now!=null)expanded=true else {tab=2;favoriteOnly=false;artistFilter=null}}
            miniGlass.onPrevious={player?.seekToPreviousMediaItem()}
            miniGlass.onNext={player?.seekToNextMediaItem()}
            miniGlass.onPlay={if(now==null){if(songs.isNotEmpty())playList(songs.toList(),0) else tab=2}else player?.let{if(it.isPlaying)it.pause() else it.play()}}
            miniGlass.bind(now?.title ?: "재생할 음악 선택",now?.artist ?: "OUR MUSIC",playing)

        }
        LaunchedEffect(now?.videoId){
            val id=now?.videoId
            miniGlass.setArtwork(null)
            if(id!=null&&id.startsWith("content://")){
                val bitmap=withContext(Dispatchers.IO){readArtwork(id)}
                miniGlass.setArtwork(bitmap)
            }
        }
        if(full){ FullPlayer(); return }
        val local=songs.toList().sortedForLibrary(sort)
        val filtered=local.filter { it.matchesSearch(query) }
        val library=local.filter { (artistFilter==null || it.artist==artistFilter) && (!favoriteOnly || favorites.contains(it.videoId)) }
        val active=now
        val openSettings: () -> Unit = {settings=true}
        val submit: () -> Unit = {query=query.trim();submittedQuery=query;group=null;searchCount++}
        val titles=listOf("홈","검색","보관함","둘러보기","라디오")
        Scaffold { inset ->
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xff10243f),Color(0xff101216),Color(0xff08090b))))) {
                BoxWithConstraints(Modifier.fillMaxSize().padding(top=inset.calculateTopPadding()).padding(horizontal=16.dp)) {
                    val wide=maxWidth>=720.dp
                    val triple=maxWidth>=1040.dp
                    Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(if(wide)24.dp else 0.dp)){
                        if(wide){
                            Column(Modifier.width(176.dp).fillMaxHeight().padding(top=16.dp,bottom=100.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                                Text("OUR MUSIC",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,letterSpacing=1.5.sp)
                                Text("음악을 나만의 방식으로",style=MaterialTheme.typography.bodySmall,color=Color(0xffa4a9b1))
                                navOrder.forEach { i -> val t=titles[i]; Surface(onClick={tab=i},shape=RoundedCornerShape(14.dp),color=if(i==tab)Color(0xff1b304a) else Color(0x10272d36)){ Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=13.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                    Icon(when(i){0->Icons.Rounded.Home;1->Icons.Rounded.Search;else->Icons.Rounded.List},contentDescription=null,modifier=Modifier.size(21.dp),tint=if(i==tab)Color(0xff69a9ff) else Color(0xffa2a7af))
                                    Text(t,fontWeight=if(i==tab)FontWeight.SemiBold else FontWeight.Normal)
                                } } }
                                HorizontalDivider(color=Color(0xff2b3037))
                                TextButton(onClick={picker.launch(arrayOf("audio/*"))}){Text("＋ 음악 가져오기")}
                                TextButton(onClick=openSettings){Text("설정 · 네트워크")}
                                Text("${local.size}곡 · 기기 음악",style=MaterialTheme.typography.bodySmall)
                            }
                        }
                        LazyColumn(Modifier.weight(1f).fillMaxHeight(),contentPadding=PaddingValues(top=16.dp,bottom=170.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                            item {
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                    Column(Modifier.weight(1f)){Text(titles[tab],style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold);Text(if(tab==0)"지금 듣고 싶은 음악" else if(tab==1)"곡, 앨범, 아티스트 찾기" else if(tab==2)"내 음악 컬렉션" else if(tab==3)"새로운 음악을 만나보세요" else "음악 연속 재생",color=Color(0xffa5aab2),style=MaterialTheme.typography.bodyMedium)}
                                    IconButton(onClick=openSettings){Icon(Icons.Rounded.Settings,contentDescription="설정",modifier=Modifier.size(23.dp))}
                                }
                            }
                            if(tab==0){
                                item {
                                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                                        listOf("전체","내 음악","온라인").forEachIndexed { index,label ->
                                            Surface(onClick={homeFilter=index},shape=RoundedCornerShape(32.dp),color=if(homeFilter==index)Color(0xff438fff) else Color(0xff26282d)){
                                                Text(label,Modifier.padding(horizontal=18.dp,vertical=10.dp),color=if(homeFilter==index)Color(0xff08192f) else Color.White,fontWeight=FontWeight.Medium)
                                            }
                                        }
                                    }
                                }
                                if(homeFilter!=2)item {
                                    Surface(shape=RoundedCornerShape(14.dp),color=Color.Transparent,border=BorderStroke(1.dp,Color(0x335b98ee))){
                                        Box(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Color(0xff15396d),Color(0xff10223e),Color(0xff121921))))) {
                                            Canvas(Modifier.matchParentSize()){
                                                val radius=size.height*.70f
                                                val center=Offset(size.width*.94f,size.height*.50f)
                                                drawCircle(Brush.radialGradient(listOf(Color(0xff367dcf),Color(0xff183455),Color(0xff0c121d)),center,radius),radius,center)
                                                for(i in 1..11)drawCircle(Color(0x29689bea),radius*i/12f,center,style=Stroke(1.1.dp.toPx()))
                                                drawCircle(Color(0xff539cff),radius*.24f,center)
                                                drawCircle(Color(0xff101c30),radius*.035f,center)
                                            }
                                            Column(Modifier.fillMaxWidth().padding(20.dp)){
                                                Text("YOUR MUSIC  /  01",color=Color(0xff9dc7ff),style=MaterialTheme.typography.labelMedium,letterSpacing=2.sp)
                                                Spacer(Modifier.height(10.dp))
                                                Text("오늘의 음악",style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold)
                                                Text(if(local.isEmpty())"나만의 음악 보관함을 시작하세요." else "좋아하는 음악을 다시 만나보세요.",Modifier.padding(top=6.dp),color=Color(0xffd0dce9),style=MaterialTheme.typography.bodyMedium)
                                                Row(Modifier.padding(top=16.dp).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                                    Button(onClick={picker.launch(arrayOf("audio/*"))}){Text("음악 가져오기")}
                                                    OutlinedButton(onClick={if(local.isNotEmpty())playList(local.shuffled(),0) else {tab=1;source=1}}){Text(if(local.isNotEmpty())"셔플 재생" else "음악 탐색")}
                                                }
                                            }
                                        }
                                    }
                                }
                                if(homeFilter!=2)item { Text("빠른 재생",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold) }
                                if(homeFilter!=2)item {
                                    val quick=local.take(8)
                                    if(quick.isNotEmpty()){
                                        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                                            quick.chunked(2).forEach { pair ->
                                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                                    pair.forEach { song ->
                                                        Surface(onClick={playList(local,local.indexOf(song))},modifier=Modifier.weight(1f),shape=RoundedCornerShape(6.dp),color=Color(0xff24282e)){
                                                            Row(Modifier.fillMaxWidth().height(60.dp),verticalAlignment=Alignment.CenterVertically){
                                                                TrackArt(song,Modifier.size(60.dp))
                                                                Text(song.title,Modifier.weight(1f).padding(horizontal=10.dp),fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium)
                                                            }
                                                        }
                                                    }
                                                    if(pair.size==1)Spacer(Modifier.weight(1f))
                                                }
                                            }
                                        }
                                    }else LazyRow(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                        if(local.isEmpty()){
                                            item{ActionTile("＋","파일 추가","기기 음악"){picker.launch(arrayOf("audio/*"))}}
                                            item{ActionTile("⌕","온라인 검색","연결 상태"){tab=1;source=1}}
                                            item{ActionTile("♡","좋아요","보관함"){tab=2;favoriteOnly=true}}
                                        }else items(local.take(12),key={it.videoId}){song->AlbumTile(song){playList(local,local.indexOf(song))}}
                                    }
                                }
                                if(homeFilter!=1)item { Row(verticalAlignment=Alignment.CenterVertically){Text("새로운 음악",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);TextButton(onClick={tab=1;source=1}){Text("더 보기")}} }
                                if(homeFilter!=1)item { EmptyCard("온라인 음악",provider.label+" · 설정에서 공급자를 변경할 수 있습니다.","온라인 검색",{tab=1;source=1;submit()}) }
                            }
                            if(tab==1){
                                item {SearchField(query=query,onQueryChange={query=it},onSubmit=submit)}
                                item {Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=source==0,onClick={source=0},label={Text("기기 음악")});FilterChip(selected=source==1,onClick={source=1;submit()},label={Text("온라인")});FilterChip(selected=source==2,onClick={source=2;submit()},label={Text("개인 서버")})}}
                                if(source==0){
                                    if(filtered.isEmpty())item {EmptyCard(if(query.isBlank())"보관함이 비어 있어요" else "일치하는 기기 음악 없음","기기에 저장된 곡만 검색합니다.","음악 추가",{picker.launch(arrayOf("audio/*"))})}
                                    else items(filtered,key={it.videoId}){song->SongRow(song){playList(filtered,filtered.indexOf(song))}}
                                } else if(source==2){
                                    item {
                                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                            Column(Modifier.weight(1f)){
                                                Text("내 음악 서버 · "+personalProfiles.size+"개")
                                                Text(if(personal.qualityFirst)"음질 우선" else "서버 순서 우선",style=MaterialTheme.typography.bodySmall)
                                            }
                                            TextButton(onClick=openSettings){Text("서버 관리")}
                                        }
                                    }
                                    if(personalBusy)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
                                    if(!personalBusy && personalResults.isEmpty())item{
                                        Text(if(personalProfiles.isEmpty())"설정에서 권한이 있는 Jellyfin 서버를 추가하세요." else "검색 결과가 없습니다. 연결 상태와 검색어를 확인하세요.",color=Color(0xffadb3bc))
                                    }
                                    items(personalResults,key={it.preferred.mediaId}){ choice ->
                                        val r=choice.preferred
                                        var versionsOpen by remember { mutableStateOf(false) }
                                        Surface(onClick={playPersonal(personalResults,personalResults.indexOf(choice))},shape=RoundedCornerShape(14.dp),color=Color(0xff191c21)){
                                            Column(Modifier.fillMaxWidth().padding(12.dp)){
                                                Row(verticalAlignment=Alignment.CenterVertically){
                                                    Column(Modifier.weight(1f)){
                                                        Text(r.title,fontWeight=FontWeight.Medium,maxLines=2)
                                                        Text(r.artist+" · "+r.sourceName,style=MaterialTheme.typography.bodySmall,color=Color(0xffa5b3c3))
                                                        Text(r.quality.label(),style=MaterialTheme.typography.labelSmall,color=Color(0xff88befc))
                                                    }
                                                    Text("▶")
                                                }
                                                if(choice.versions.size>1){
                                                    Box{
                                                        TextButton(onClick={versionsOpen=true}){Text("버전 "+choice.versions.size+"개")}
                                                        DropdownMenu(expanded=versionsOpen,onDismissRequest={versionsOpen=false}){
                                                            choice.versions.forEach { v ->
                                                                DropdownMenuItem(text={Text(v.sourceName+" · "+v.quality.label())},onClick={versionsOpen=false;playPersonal(personalResults,personalResults.indexOf(choice),v)})
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    item {
                                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                            Text(provider.label+" · "+(providers.status[provider] ?: "연결 전"),Modifier.weight(1f))
                                            TextButton(onClick=openSettings){Text("공급자 설정")}
                                        }
                                    }
                                    item {
                                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                            CatalogKind.entries.filter { provider!=SourceProvider.YOUTUBE || it!=CatalogKind.ALBUM }.forEach { k ->
                                                FilterChip(selected=catalogKind==k,onClick={group=null;catalogKind=k},label={Text(k.title)})
                                            }
                                        }
                                    }
                                    if(group!=null)item {TextButton(onClick={group=null;searchCount++}){Text("‹ "+group!!.title+" · 검색 결과")}}
                                    if(catalogBusy)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
                                    if(catalogMessage.isNotBlank())item{Text(catalogMessage,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                                    items(catalog.distinctBy{it.kind.name+it.id},key={it.kind.name+it.id}){ entry ->
                                        Surface(onClick={
                                            if(entry.provider==SourceProvider.YOUTUBE)openCatalog(entry)
                                            else if(entry.kind==CatalogKind.TRACK){
                                                val queue=catalog.filter{it.kind==CatalogKind.TRACK}
                                                playList(queue.map(::catalogSong),queue.indexOf(entry).coerceAtLeast(0))
                                            } else group=entry
                                        },shape=RoundedCornerShape(14.dp),color=Color(0xff191c21)){
                                            Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                                Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xff234d80)),contentAlignment=Alignment.Center){Text(if(entry.kind==CatalogKind.TRACK)"♫" else "▤")}
                                                Column(Modifier.weight(1f)){Text(entry.title,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Medium);Text(entry.provider.label+" · "+entry.kind.title+if(entry.subtitle.isBlank())"" else " · "+entry.subtitle,style=MaterialTheme.typography.bodySmall,color=Color(0xffadb3bc))}
                                                Text(if(entry.provider==SourceProvider.YOUTUBE)"열기" else if(entry.kind==CatalogKind.TRACK)"▶" else "›")
                                            }
                                        }
                                    }
                                }
                            }
                            if(tab==2){
                                item{Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=!favoriteOnly&&artistFilter==null,onClick={favoriteOnly=false;artistFilter=null},label={Text("모든 곡")});FilterChip(selected=favoriteOnly,onClick={favoriteOnly=!favoriteOnly},label={Text("좋아요")});FilterChip(selected=sort==LocalMusicSort.DATE_ADDED,onClick={sort=if(sort==LocalMusicSort.TITLE_ASC)LocalMusicSort.DATE_ADDED else LocalMusicSort.TITLE_ASC},label={Text("최근순")});TextButton(onClick={picker.launch(arrayOf("audio/*"))}){Text("＋ 추가")}}}
                                item {LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){items(local.map{it.artist}.distinct()){artist->FilterChip(selected=artistFilter==artist,onClick={artistFilter=if(artistFilter==artist)null else artist},label={Text(artist,maxLines=1)})}}}
                                if(library.isEmpty())item{EmptyCard("표시할 음악이 없어요","음악 파일을 추가하면 이곳에 곡과 아티스트가 표시됩니다.","파일 가져오기",{picker.launch(arrayOf("audio/*"))})}
                                else items(library,key={it.videoId}){song->SongRow(song){playList(library,library.indexOf(song))}}
                            }
                            if(tab==3){
                                item{Text("장르 탐색",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
                                item{
                                    listOf(listOf("Pop","Rock"),listOf("Jazz","Electronic"),listOf("Classical","Ambient")).forEach { pair ->
                                        Row(Modifier.fillMaxWidth().padding(bottom=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                            pair.forEach { genre ->
                                                Surface(onClick={query=genre;source=0;tab=1},modifier=Modifier.weight(1f),shape=RoundedCornerShape(10.dp),color=Color(0xff17375b)){
                                                    Text(genre,Modifier.padding(22.dp),fontWeight=FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }
                                }
                                item{EmptyCard("온라인 탐색",provider.label+" 검색을 이용하려면 공급자를 설정하세요.","온라인 검색",{tab=1;source=1;submit()})}
                            }
                            if(tab==4){
                                item{Text("음악 라디오",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
                                item{EmptyCard("내 음악 믹스","저장한 음악을 무작위 순서로 연속 재생합니다.","재생 시작",{if(local.isNotEmpty())playList(local.shuffled(),0) else picker.launch(arrayOf("audio/*"))})}

                            }
                            if(note.isNotEmpty())item{Text(note,color=MaterialTheme.colorScheme.error)}
                        }
                        if(triple && active!=null){
                            Column(Modifier.width(240.dp).padding(top=26.dp,bottom=170.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                                Text("지금 재생 중",style=MaterialTheme.typography.titleLarge)
                                Surface(onClick={expanded=true},shape=RoundedCornerShape(20.dp),color=Color(0xff181c22)){
                                    Column(Modifier.fillMaxWidth().padding(18.dp),horizontalAlignment=Alignment.CenterHorizontally){TrackArt(active,Modifier.fillMaxWidth().aspectRatio(1f));Text(active.title,Modifier.padding(top=10.dp),maxLines=2,fontWeight=FontWeight.Bold);Text(active.artist,color=Color(0xffa6adb6),maxLines=1);Button(onClick={expanded=true}){Text("플레이어 열기")}}
                                }
                            }
                        }
                    }
                }

            }
        }
        if(settings)ProviderSettings(this,providers,registry,personal,personalRegistry,onImport={networkPicker.launch(arrayOf("*/*"))},onConf={confExport.launch("provider.conf")},onZip={zipExport.launch("OUR-MUSIC-provider.zip")},onDismiss={settings=false},onMusic={openOfficial("https://music.youtube.com/")},onExternal={url->openOfficial(url)})
    }
    @Composable private fun ActionTile(icon:String,title:String,sub:String,onClick:()->Unit){
        Surface(onClick=onClick,modifier=Modifier.width(158.dp),shape=RoundedCornerShape(18.dp),color=Color(0xff1c2026),border=BorderStroke(1.dp,Color(0xff2a3038))){
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(Color(0xff193757)),contentAlignment=Alignment.Center){Text(icon,style=MaterialTheme.typography.headlineMedium,color=Color(0xff75b1ff))};Text(title,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis);Text(sub,style=MaterialTheme.typography.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis,color=Color(0xffa6abb2))}
        }
    }
    @Composable private fun EmptyCard(title:String,body:String,action:String,onClick:()->Unit){
        Surface(shape=RoundedCornerShape(20.dp),color=Color(0xff191c21)){Column(Modifier.fillMaxWidth().padding(22.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Text(title,style=MaterialTheme.typography.titleLarge);Text(body,color=Color(0xffadb3bc));OutlinedButton(onClick=onClick){Text(action)}}}
    }
    private val artworkCache=android.util.LruCache<String,Bitmap>(24)
    private fun readArtwork(id:String):Bitmap?{
        if(!id.startsWith("content://"))return null
        artworkCache.get(id)?.let{return it}
        return try{
            val reader=MediaMetadataRetriever()
            val bytes=try{reader.setDataSource(this,Uri.parse(id));reader.embeddedPicture}finally{reader.release()}
            if(bytes==null)null else{
                val size=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeByteArray(bytes,0,bytes.size,size)
                var sample=1
                while(maxOf(size.outWidth,size.outHeight)/sample>768)sample*=2
                BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply{inSampleSize=sample})?.also{artworkCache.put(id,it)}
            }
        }catch(_:Exception){null}
    }
    @Composable private fun AlbumTile(song:Song,onClick:()->Unit){
        Surface(onClick=onClick,modifier=Modifier.width(150.dp),shape=RoundedCornerShape(18.dp),color=Color.Transparent){
            Column(Modifier.padding(4.dp)){
                TrackArt(song,Modifier.fillMaxWidth().aspectRatio(1f))
                Text(song.title,Modifier.padding(top=9.dp),fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(song.artist,style=MaterialTheme.typography.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis,color=Color(0xffa6abb2))
            }
        }
    }
    @Composable private fun TrackArt(song:Song,modifier:Modifier){
        val localArt by produceState<Bitmap?>(null,song.videoId){
            value=if(song.videoId.startsWith("content://"))withContext(Dispatchers.IO){readArtwork(song.videoId)} else null
        }
        Box(modifier.clip(RoundedCornerShape(5.dp)).background(Brush.linearGradient(listOf(Color(0xff234d80),Color(0xff142237)))),contentAlignment=Alignment.Center){
            val bitmap=localArt
            if(bitmap!=null)Image(bitmap.asImageBitmap(),contentDescription="앨범 아트",modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            else Text("♫",style=MaterialTheme.typography.headlineMedium,color=Color(0xffb5d7ff))
        }
    }
    @Composable private fun SongRow(song:Song,onClick:()->Unit){
        Surface(onClick=onClick,shape=RoundedCornerShape(14.dp),color=Color(0x001e1e26)){
            Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                TrackArt(song,Modifier.size(54.dp))
                Column(Modifier.weight(1f)){Text(song.title,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis);Text(song.artist,style=MaterialTheme.typography.bodySmall,color=Color(0xffadb3bc),maxLines=1)}
                TextButton(onClick={toggleFavorite(song)}){Text(if(favorites.contains(song.videoId))"♥" else "♡")}
                Icon(Icons.Rounded.PlayArrow,contentDescription=null,modifier=Modifier.size(20.dp),tint=Color(0xff438fff))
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
        val actionScope=rememberCoroutineScope()
        var offlineBusy by remember(song.videoId){mutableStateOf(false)}
        var showLyrics by remember { mutableStateOf(false) }
        val savedLyrics=remember(song.videoId){getSharedPreferences("lyrics_v3",MODE_PRIVATE).getString(OfflineLibrary.fileKey(song.videoId),"").orEmpty()}
        val lyricRaw=lyricCache[song.videoId] ?: savedLyrics
        val lyricLines=remember(lyricRaw){TimedLyrics.parse(lyricRaw)}
        val lineIndex=TimedLyrics.active(lyricLines,position)
        val currentLine=lyricLines.getOrNull(lineIndex)
        val nextLine=lyricLines.getOrNull(lineIndex+1)
        val cover by produceState<Bitmap?>(null,song.videoId){
            if(!song.videoId.startsWith("content://")){value=null;return@produceState}
            value=withContext(Dispatchers.IO){
                try{
                    val reader=MediaMetadataRetriever()
                    try{reader.setDataSource(this@MainActivity,Uri.parse(song.videoId));reader.embeddedPicture?.let { BitmapFactory.decodeByteArray(it,0,it.size) }}finally{reader.release()}
                }catch(_:Exception){null}
            }
        }
        LaunchedEffect(c,song.videoId,showLyrics){
            while(true){ duration=c.duration.coerceAtLeast(0L);if(!sliding)position=c.currentPosition.coerceAtLeast(0L);delay(if(showLyrics)80 else 250) }
        }
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xff16345a),Color(0xff11171f),Color(0xff08090b)))).systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                TextButton(onClick={expanded=false}){Text("⌄ 닫기")}
                Text("NOW PLAYING",Modifier.weight(1f))
                TextButton(onClick={toggleFavorite(song)}){Text(if(favorites.contains(song.videoId))"♥" else "♡")}
            }
            Spacer(Modifier.height(20.dp))
            Box(Modifier.widthIn(max=420.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(22.dp)).background(Color(0xff1c2939)),contentAlignment=Alignment.Center){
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
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                TextButton(onClick={showLyrics=!showLyrics}){Text(if(showLyrics)"가사 닫기" else "동기화 가사")}
                TextButton(onClick={lyricTarget=song.videoId;lyricPicker.launch(arrayOf("*/*"));showLyrics=true}){Text("LRC 가져오기")}
                TextButton(enabled=!offlineBusy,onClick={offlineBusy=true;actionScope.launch {
                    try {
                        val uri=withContext(Dispatchers.IO){OfflineLibrary.save(applicationContext,song.videoId,providers)}
                        if(songs.none { it.videoId==uri.toString() }){songs.add(Song(uri.toString(),song.title,song.artist,song.albumName,System.currentTimeMillis()/1000));saveSongs()}
                        note="오프라인 저장 완료 · 보관함에서 재생 가능"
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){note=e.message ?: "오프라인 저장 실패"}
                    finally{offlineBusy=false}
                }}){Text(if(offlineBusy)"저장 중" else "오프라인 저장")}
            }
            if(showLyrics){
                Surface(Modifier.fillMaxWidth().padding(top=8.dp),shape=RoundedCornerShape(16.dp),color=Color(0xff1b2635)){
                    Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                        Text("동기화 가사",style=MaterialTheme.typography.titleMedium)
                        if(lyricLines.isEmpty())Text("사용 권한이 있는 LRC 또는 Enhanced LRC 파일을 가져오세요.")
                        else if(currentLine==null)Text("가사 시작 대기 중")
                        else if(currentLine.words.isEmpty())Text(currentLine.text,style=MaterialTheme.typography.headlineSmall,color=Color(0xff9fc9ff))
                        else Text(androidx.compose.ui.text.buildAnnotatedString {
                            currentLine.words.forEach { word ->
                                pushStyle(androidx.compose.ui.text.SpanStyle(color=if(word.timeMs<=position)Color(0xff90c2ff) else Color(0xff818994),fontWeight=if(word.timeMs<=position)FontWeight.Bold else FontWeight.Normal))
                                append(word.text);pop()
                            }
                        },style=MaterialTheme.typography.headlineSmall)
                        nextLine?.let{Text(it.text,color=Color(0xff818994),modifier=Modifier.clickable{c.seekTo(it.timeMs)})}
                    }
                }
            }
            if(note.isNotBlank())Text(note,style=MaterialTheme.typography.bodySmall,color=Color(0xffa5c8eb))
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
