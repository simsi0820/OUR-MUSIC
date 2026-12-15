package com.ourmusic.foundation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderSettings(
    context:Context,store:ProviderStore,registry:ProviderRegistry,tidalAccount:TidalAccountManager,onTidalConnect:(String)->Unit,
    importMessage:String,importError:Boolean,onImport:()->Unit,onConf:()->Unit,onZip:()->Unit,onDismiss:()->Unit,onMusic:()->Unit,onExternal:(String)->Unit
) {
    var selected by remember(store.config) { mutableStateOf(store.config.provider) }
    var enabled by remember(store.config) { mutableStateOf(store.config.enabled) }
    var qualityFirst by remember(store.config) { mutableStateOf(store.config.qualityFirst) }
    var timeout by remember(store.config) { mutableFloatStateOf(store.config.timeoutMs/1000f) }
    var retries by remember(store.config) { mutableIntStateOf(store.config.retries) }
    var message by remember { mutableStateOf("") }
    val audioPrefs=remember { context.getSharedPreferences("audio_v3",Context.MODE_PRIVATE) }
    var eq by remember { mutableStateOf(audioPrefs.getString("eq","OFF").orEmpty()) }
    val gains=remember { mutableStateListOf<Float>().apply { (0..4).forEach { add(audioPrefs.getInt("eq_b"+it,0).toFloat()) } } }
    var reverb by remember { mutableStateOf(audioPrefs.getString("reverb","OFF").orEmpty()) }
    var reverbLevel by remember { mutableFloatStateOf(audioPrefs.getFloat("reverb_level",.25f)) }
    var networkStatus by remember { mutableStateOf("") }
    var diagnostics by remember { mutableStateOf<List<String>>(emptyList()) }
    fun save():Boolean {
        return try {
            store.save(ProviderConfig(selected,enabled,qualityFirst,timeout.toInt()*1000,retries))
            message="설정 저장됨"; true
        } catch(e:Exception) { message=e.message ?: "설정 오류"; false }
    }
    AlertDialog(onDismissRequest=onDismiss,title={Text("음원 · 네트워크 · 오디오")},text={
        Column(Modifier.heightIn(max=560.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("스트리밍 서비스 모듈",style=MaterialTheme.typography.titleMedium)
            Text("YouTube Music은 기본 서비스입니다. 다른 서비스를 추가하거나 순서를 변경할 수 있습니다.",style=MaterialTheme.typography.bodySmall)
            enabled.forEachIndexed { i,p ->
                key(p){
                    Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=MaterialTheme.shapes.medium){
                        Column(Modifier.fillMaxWidth().padding(10.dp)){
                            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                RadioButton(selected=selected==p,onClick={selected=p})
                                Column(Modifier.weight(1f)){
                                    Text(p.label)
                                    Text(if(p==SourceProvider.TIDAL)tidalAccount.status else if(p==SourceProvider.YOUTUBE)"공식 브라우저 · 웹 플레이어" else "공식 앱/웹 열기",style=MaterialTheme.typography.bodySmall)
                                }
                                TextButton(onClick={onExternal(registry.module(p).openHome())}){Text("열기")}
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                TextButton(enabled=i>0,onClick={enabled=enabled.toMutableList().apply{add(i-1,removeAt(i))}}){Text("↑ 우선")}
                                TextButton(enabled=i<enabled.lastIndex,onClick={enabled=enabled.toMutableList().apply{add(i+1,removeAt(i))}}){Text("↓")}
                                if(p!=SourceProvider.YOUTUBE)TextButton(onClick={enabled=enabled-p;if(selected==p)selected=SourceProvider.YOUTUBE}){Text("삭제")}
                            }
                        }
                    }
                }
            }
            SourceProvider.entries.filter{it !in enabled}.forEach{p->
                OutlinedButton(onClick={enabled=enabled+p}){Text("+ "+p.label+" 추가")}
            }
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                Text("TIDAL·Qobuz 먼저 표시",Modifier.weight(1f))
                Switch(checked=qualityFirst,onCheckedChange={qualityFirst=it})
            }
            Text("서비스 표시 순서입니다. 실제 스트림 품질 비교 및 자동 전환은 정식 재생 SDK 권한이 필요합니다.",style=MaterialTheme.typography.bodySmall)
            Text("YouTube Music 전용 브라우저 모드 · API 키가 필요하지 않습니다. 로그인과 재생은 공식 웹에서 처리됩니다.",style=MaterialTheme.typography.bodySmall)
            TextButton(onClick=onMusic){Text("YouTube Music 웹 플레이어 열기")}
            HorizontalDivider()
            TidalAccountPanel(context,tidalAccount,onTidalConnect,onOfficialQobuz={onExternal(registry.module(SourceProvider.QOBUZ).openHome())})
            HorizontalDivider()
            Text("인터넷 연결",style=MaterialTheme.typography.titleMedium)
            Text("일반 인터넷을 사용합니다. 설정 파일을 가져오지 않아도 됩니다.",style=MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick={
                networkStatus=try{
                    val cm=context.getSystemService(ConnectivityManager::class.java)
                    val caps=cm?.let { it.getNetworkCapabilities(it.activeNetwork) }
                    when {
                        caps==null -> "네트워크에 연결되어 있지 않습니다."
                        !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> "인터넷 사용이 가능한 네트워크가 아닙니다."
                        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> "인터넷 연결 확인됨 · 서비스 자체 연결 여부는 별도입니다."
                        else -> "네트워크 연결됨 · 인터넷 접속은 확인되지 않았습니다."
                    }
                }catch(_:Exception){"연결 상태 확인에 실패했습니다."}
            }){Text("인터넷 연결 확인")}
            if(networkStatus.isNotBlank())Text(networkStatus,style=MaterialTheme.typography.bodySmall)
            Text("연결 시간 제한 · "+timeout.toInt()+"초")
            Slider(value=timeout,onValueChange={timeout=it},valueRange=3f..30f,steps=26)
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                (0..2).forEach { n -> FilterChip(selected=retries==n,onClick={retries=n},label={Text("재시도 "+n)}) }
            }
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Button(onClick={save()}){Text("저장")}
            }
            HorizontalDivider()
            Text("모듈 설정 파일",style=MaterialTheme.typography.titleMedium)
            Text("아워뮤직에서 내보낸 CONF, CONF.TXT, ZIP을 지원합니다. VPN 설정은 지원하지 않습니다. 파일 확장자가 아닌 내용으로 형식을 확인합니다.",style=MaterialTheme.typography.bodySmall)
            TextButton(onClick=onImport){Text("CONF / TXT / ZIP 가져오기")}
            if(importMessage.isNotBlank())Text(importMessage,color=if(importError)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.bodySmall)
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
