package com.ourmusic.foundation

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.AtomicFile
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import java.io.File

/** User-approved WireGuard connection for this application, not a device-wide VPN.
 * Never writes profile contents to logs or includes server credentials in the APK. */
internal class NetworkProfiles private constructor(private val app:Context) {
    companion object {
        @Volatile private var instance:NetworkProfiles?=null
        fun get(context:Context):NetworkProfiles = instance ?: synchronized(this) {
            instance ?: NetworkProfiles(context.applicationContext).also{instance=it}
        }
        private const val MAX_CONFIG=65536
        private const val MAX_ARCHIVE=4*1024*1024
        private const val MAX_ENTRIES=64
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val handler=Handler(Looper.getMainLooper())
    private val storage=AtomicFile(File(app.filesDir,"network-profile.conf"))
    private val prefs=app.getSharedPreferences("network_profile",Context.MODE_PRIVATE)
    private val backend by lazy { GoBackend(app) }
    private val tunnel=object: Tunnel {
        override fun getName()="OUR_MUSIC"
        override fun onStateChange(newState:Tunnel.State){
            handler.post { connected=newState==Tunnel.State.UP }
        }
    }
    var connected by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var profileName by mutableStateOf(if(storage.baseFile.exists())prefs.getString("name","저장된 프로필") ?: "저장된 프로필" else ""); private set
    var status by mutableStateOf("연결되지 않음"); private set
    private var candidates by mutableStateOf<List<Pair<String,ByteArray>>>(emptyList())
    val choices:List<String> get()=candidates.map{it.first}

    private fun bounded(input:InputStream,limit:Int):ByteArray {
        val output=ByteArrayOutputStream()
        val buffer=ByteArray(4096)
        while(true){
            val n=input.read(buffer)
            if(n<0)break
            require(output.size()+n<=limit){"File too large"}
            output.write(buffer,0,n)
        }
        return output.toByteArray()
    }
    private fun scoped(raw:ByteArray):ByteArray {
        val source=raw.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        // Ignore imported app lists; restrict the profile to this app only.
        var inInterface=false
        var interfaceCount=0
        val output=mutableListOf<String>()
        for(line in source.lineSequence()){
            val trimmed=line.substringBefore('#').trim()
            if(trimmed.startsWith("[")&&trimmed.endsWith("]")){
                inInterface=trimmed.equals("[Interface]",ignoreCase=true)
                output.add(line)
                if(inInterface){
                    interfaceCount++
                    output.add("IncludedApplications = "+app.packageName)
                }
                continue
            }
            val key=trimmed.substringBefore('=').trim()
            if(inInterface&&(key.equals("IncludedApplications",true)||key.equals("ExcludedApplications",true)))continue
            output.add(line)
        }
        require(interfaceCount==1)
        val bytes=output.joinToString("\n").toByteArray(Charsets.UTF_8)
        Config.parse(ByteArrayInputStream(bytes))
        return bytes
    }
    private fun readProfiles(uri:Uri):List<Pair<String,ByteArray>> {
        val name=app.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{
            if(it.moveToFirst())it.getString(0) else null
        } ?: "profile.conf"
        val data=app.contentResolver.openInputStream(uri)?.use{bounded(it,MAX_ARCHIVE)} ?: error("Unreadable")
        val zip=data.size>=4&&data[0]==0x50.toByte()&&data[1]==0x4b.toByte()
        if(!zip){
            require(data.size<=MAX_CONFIG)
            return listOf(name.take(80) to scoped(data))
        }
        val result=mutableListOf<Pair<String,ByteArray>>()
        ZipInputStream(ByteArrayInputStream(data)).use{ stream ->
            var count=0
            var total=0
            while(true){
                val entry=stream.nextEntry ?: break
                require(++count<=MAX_ENTRIES)
                // Do not extract paths; only bounded in-memory reads of conf entries.
                val bytes=bounded(stream,MAX_CONFIG)
                total+=bytes.size
                require(total<=MAX_ARCHIVE)
                if(!entry.isDirectory&&entry.name.endsWith(".conf",true)){
                    result.add(entry.name.substringAfterLast('/').substringAfterLast('\\').take(80) to scoped(bytes))
                }
                stream.closeEntry()
            }
        }
        require(result.isNotEmpty())
        return result
    }
    fun importFile(uri:Uri){
        if(busy||connected)return
        busy=true;status="프로필 검사 중"
        scope.launch {
            try {
                val found=withContext(Dispatchers.IO){readProfiles(uri)}
                candidates=found
                if(found.size==1){save(0)}else status="ZIP 안의 프로필을 선택하세요."
            }catch(_:Exception){candidates=emptyList();status="가져오기 실패: 파일 형식 또는 크기를 확인하세요."}
            finally{busy=false}
        }
    }
    private suspend fun save(index:Int){
        val (name,data)=candidates[index]
        withContext(Dispatchers.IO){
            val stream=storage.startWrite()
            try{stream.write(data);storage.finishWrite(stream)}
            catch(e:Exception){storage.failWrite(stream);throw e}
            prefs.edit().putString("name",name).apply()
        }
        profileName=name;candidates=emptyList();status="프로필 저장됨 · 연결 대기"
    }
    fun choose(index:Int){
        if(busy||connected||index !in candidates.indices)return
        busy=true
        scope.launch{
            try{save(index)}catch(_:Exception){status="프로필 저장 실패"}
            finally{busy=false}
        }
    }
    fun cancelChoice(){candidates=emptyList();status="선택 취소"}
    fun permissionDenied(){status="Android VPN 연결 승인 필요"}
    fun connect(){
        if(busy||connected||profileName.isBlank())return
        busy=true;status="연결 중"
        scope.launch {
            try {
                val state=withContext(Dispatchers.IO){
                    val config=storage.openRead().use{Config.parse(it)}
                    backend.setState(tunnel,Tunnel.State.UP,config)
                }
                connected=state==Tunnel.State.UP
                status=if(connected)"터널 활성화됨 · 실제 서버 통신은 별도 확인 필요" else "연결 실패"
            }catch(_:Exception){connected=false;status="연결 실패: 프로필 및 서버 상태 확인"}
            finally{busy=false}
        }
    }
    fun disconnect(){
        if(busy||!connected)return
        busy=true
        scope.launch{
            try{
                val state=withContext(Dispatchers.IO){backend.setState(tunnel,Tunnel.State.DOWN,null)}
                connected=state==Tunnel.State.UP;status=if(connected)"해제 실패" else "연결 해제됨"
            }catch(_:Exception){status="연결 해제 실패"}
            finally{busy=false}
        }
    }
    fun remove(){
        if(busy||connected)return
        storage.delete();prefs.edit().remove("name").apply()
        profileName="";candidates=emptyList();status="프로필 삭제됨"
    }
}

@Composable
internal fun NetworkSettings(network:NetworkProfiles,onImport:()->Unit,onConnect:()->Unit,onDismiss:()->Unit){
    AlertDialog(onDismissRequest=onDismiss,title={Text("설정 · 네트워크")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text("앱 전용 WireGuard")
            Text("신뢰할 수 있는 개인 또는 관리자가 승인한 서버의 프로필을 사용하세요. 다른 앱에는 적용되지 않으며 라우팅 범위는 프로필 설정을 따릅니다.",style=MaterialTheme.typography.bodySmall)
            Text(if(network.profileName.isBlank())"저장된 프로필 없음" else "선택: "+network.profileName)
            Text(network.status,style=MaterialTheme.typography.bodySmall)
            if(network.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(onClick=onImport,enabled=!network.busy&&!network.connected,modifier=Modifier.fillMaxWidth()){Text(".conf / .zip 가져오기 및 교체")}
            network.choices.forEachIndexed{index,name->
                TextButton(onClick={network.choose(index)},enabled=!network.busy&&!network.connected){Text(name)}
            }
            if(network.choices.isNotEmpty())TextButton(onClick={network.cancelChoice()},enabled=!network.busy){Text("선택 취소")}
            Button(onClick={if(network.connected)network.disconnect() else onConnect()},enabled=!network.busy&&network.profileName.isNotBlank(),modifier=Modifier.fillMaxWidth()){Text(if(network.connected)"연결 해제" else "VPN 연결")}
            TextButton(onClick={network.remove()},enabled=!network.busy&&!network.connected&&network.profileName.isNotBlank()){Text("저장 프로필 삭제")}
            Text("온라인 음원: 연결된 제공자 없음",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={TextButton(onClick=onDismiss){Text("닫기")}})
}
