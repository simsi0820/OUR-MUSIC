package com.ourmusic.foundation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderSettings(
    context:Context,store:ProviderStore,registry:ProviderRegistry,personal:PersonalSourceStore,personalRegistry:PersonalSourceRegistry,
    onImport:()->Unit,onConf:()->Unit,onZip:()->Unit,onDismiss:()->Unit,onMusic:()->Unit,onExternal:(String)->Unit
) {
    val scope=rememberCoroutineScope()
    var selected by remember(store.config) { mutableStateOf(store.config.provider) }
    var server by remember(store.config) { mutableStateOf(store.config.server) }
    var key by remember(store.youtubeKey) { mutableStateOf(store.youtubeKey) }
    var token by remember(store.jellyfinToken) { mutableStateOf(store.jellyfinToken) }
    var timeout by remember(store.config) { mutableFloatStateOf(store.config.timeoutMs/1000f) }
    var retries by remember(store.config) { mutableIntStateOf(store.config.retries) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val audioPrefs=remember { context.getSharedPreferences("audio_v3",Context.MODE_PRIVATE) }
    var eq by remember { mutableStateOf(audioPrefs.getString("eq","OFF").orEmpty()) }
    val gains=remember { mutableStateListOf<Float>().apply { (0..4).forEach { add(audioPrefs.getInt("eq_b"+it,0).toFloat()) } } }
    var reverb by remember { mutableStateOf(audioPrefs.getString("reverb","OFF").orEmpty()) }
    var reverbLevel by remember { mutableFloatStateOf(audioPrefs.getFloat("reverb_level",.25f)) }
    var diagnostics by remember { mutableStateOf<List<String>>(emptyList()) }
    fun save():Boolean {
        return try {
            store.save(ProviderConfig(selected,server,timeout.toInt()*1000,retries),key.trim(),token.trim())
            message="설정 저장됨"; true
        } catch(e:Exception) { message=e.message ?: "설정 오류"; false }
    }
    AlertDialog(onDismissRequest=onDismiss,title={Text("음원 · 네트워크 · 오디오")},text={
        Column(Modifier.heightIn(max=560.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("활성 음원 공급자",style=MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                SourceProvider.entries.forEach { p -> FilterChip(selected=selected==p,onClick={selected=p},label={Text(p.label)}) }
            }
            SourceProvider.entries.forEach { p -> Text(p.label+" · "+(store.status[p] ?: "확인 전"),style=MaterialTheme.typography.bodySmall) }
            OutlinedTextField(key,{key=it},label={Text("YouTube Data API 키")},singleLine=true,visualTransformation=PasswordVisualTransformation())
            Text("YouTube 검색 결과는 공식 앱 또는 웹에서 재생합니다.",style=MaterialTheme.typography.bodySmall)
            TextButton(onClick=onMusic){Text("YouTube Music 공식 앱/웹 열기")}
            Text("공식 외부 서비스",style=MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                TextButton(onClick={onExternal("https://open.spotify.com/")}){Text("Spotify")}
                TextButton(onClick={onExternal("https://listen.tidal.com/")}){Text("TIDAL")}
                TextButton(onClick={onExternal("https://play.qobuz.com/")}){Text("Qobuz")}
            }
            Text("공식 앱/웹 열기 · 계정 연동 및 내부 재생은 아직 지원하지 않습니다.",style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(server,{server=it},label={Text("Jellyfin HTTPS 서버")},singleLine=true)
            OutlinedTextField(token,{token=it},label={Text("Jellyfin 연결 토큰")},singleLine=true,visualTransformation=PasswordVisualTransformation())
            Text("사용 권한을 받은 음악 서버만 연결하세요. 서버를 바꾸면 기존 토큰은 삭제됩니다.",style=MaterialTheme.typography.bodySmall)
            Text("연결 시간 제한 · "+timeout.toInt()+"초")
            Slider(value=timeout,onValueChange={timeout=it},valueRange=3f..30f,steps=26)
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                (0..2).forEach { n -> FilterChip(selected=retries==n,onClick={retries=n},label={Text("재시도 "+n)}) }
            }
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Button(onClick={save()}){Text("저장")}
                OutlinedButton(enabled=!busy,onClick={if(save()){busy=true;scope.launch {
                    try {registry.check(selected);message=selected.label+" 연결 확인 완료"}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){message=e.message ?: "연결 실패"}
                    finally{busy=false}
                }}}){Text(if(busy)"확인 중" else "연결 테스트")}
            }
            HorizontalDivider()
            PersonalSourceSettings(personal,personalRegistry)
            HorizontalDivider()
            Text("모듈 설정 파일",style=MaterialTheme.typography.titleMedium)
            Text("CONF/ZIP은 기존 공급자와 연결 설정만 포함합니다. 개인 서버 프로필과 API 키·토큰은 내보내지 않습니다.",style=MaterialTheme.typography.bodySmall)
            TextButton(onClick=onImport){Text("CONF / ZIP 가져오기")}
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                TextButton(onClick={if(save())onConf()}){Text("CONF 내보내기")}
                TextButton(onClick={if(save())onZip()}){Text("ZIP 내보내기")}
            }
            HorizontalDivider()
            Text("오디오 EQ",style=MaterialTheme.typography.titleMedium)
            Column {
                listOf("OFF" to "끄기","BASS" to "저음","VOICE" to "보컬","TREBLE" to "고음","CUSTOM" to "사용자 설정").forEach { (id,name) ->
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){RadioButton(selected=eq==id,onClick={eq=id;audioPrefs.edit().putString("eq",id).apply()});Text(name)}
                }
            }
            if(eq=="CUSTOM"){
                listOf("60 Hz","250 Hz","1 kHz","4 kHz","12 kHz").forEachIndexed { i,name ->
                    Text(name+" · "+gains[i].toInt()+" dB")
                    Slider(value=gains[i],onValueChange={gains[i]=it},onValueChangeFinished={audioPrefs.edit().putInt("eq_b"+i,gains[i].toInt()).apply()},valueRange=-6f..6f,steps=11)
                }
            }
            Text("리버브",style=MaterialTheme.typography.titleMedium)
            listOf("OFF" to "끄기","ROOM" to "룸","HALL" to "홀","PLATE" to "플레이트").forEach { (id,name) ->
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){RadioButton(selected=reverb==id,onClick={reverb=id;audioPrefs.edit().putString("reverb",id).apply()});Text(name)}
            }
            if(reverb!="OFF"){
                Text("리버브 강도 · "+(reverbLevel*100).toInt()+"%")
                Slider(value=reverbLevel,onValueChange={reverbLevel=it},onValueChangeFinished={audioPrefs.edit().putFloat("reverb_level",reverbLevel).apply()},valueRange=0f..0.65f)
            }
            Text("EQ 및 리버브는 기기의 오디오 효과 지원 여부에 따라 적용됩니다.",style=MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            Text("오디오 장치 진단",style=MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick={diagnostics=OutputDiagnostics.read(context)}){Text("출력 장치 조회")}
            diagnostics.forEach { Text(it,style=MaterialTheme.typography.bodySmall) }
            Text("Bit-perfect 믹서 지원은 실제 재생 전체의 Bit-perfect 보장이 아닙니다.",style=MaterialTheme.typography.bodySmall)
            if(message.isNotBlank())Text(message,style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={TextButton(onClick=onDismiss){Text("닫기")}})
}
