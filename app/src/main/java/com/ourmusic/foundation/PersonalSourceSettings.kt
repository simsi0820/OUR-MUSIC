package com.ourmusic.foundation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun PersonalSourceSettings(store:PersonalSourceStore,registry:PersonalSourceRegistry) {
    val scope=rememberCoroutineScope()
    var name by remember{mutableStateOf("")}
    var url by remember{mutableStateOf("")}
    var token by remember{mutableStateOf("")}
    var edit by remember{mutableStateOf<PersonalProfile?>(null)}
    var message by remember{mutableStateOf("")}
    Text("개인 음악 서버",style=MaterialTheme.typography.titleMedium)
    Text("사용 권한이 있는 Jellyfin 음악 보관함을 여러 개 등록할 수 있습니다. 검색은 이 목록의 서버에만 전달됩니다.",style=MaterialTheme.typography.bodySmall)
    Row(verticalAlignment=Alignment.CenterVertically){
        Text("음질 우선",Modifier.weight(1f));Switch(checked=store.qualityFirst,onCheckedChange={store.options(quality=it)})
    }
    Text(if(store.qualityFirst)"무손실 및 원본 음질 정보 우선, 동일 조건에서는 서버 순서 적용" else "사용자 서버 순서를 우선 적용",style=MaterialTheme.typography.bodySmall)
    Row(verticalAlignment=Alignment.CenterVertically){
        Text("같은 녹음의 다른 개인 서버로 재시도",Modifier.weight(1f));Switch(checked=store.fallback,onCheckedChange={store.options(failover=it)})
    }
    store.profiles.forEachIndexed { i,p ->
        key(p.id){
            Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=MaterialTheme.shapes.medium){
                Column(Modifier.fillMaxWidth().padding(8.dp)){
                    Text((i+1).toString()+". "+p.name)
                    Text(store.status[p.id] ?: "확인 전",style=MaterialTheme.typography.bodySmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(3.dp)){
                        TextButton(enabled=i>0,onClick={store.move(p.id,-1)}){Text("↑")}
                        TextButton(enabled=i<store.profiles.lastIndex,onClick={store.move(p.id,1)}){Text("↓")}
                        TextButton(enabled=store.status[p.id]!="확인 중",onClick={scope.launch{registry.test(p)}}){Text("테스트")}
                        TextButton(onClick={edit=p;name=p.name;url=p.server;token=""}){Text("갱신")}
                        TextButton(onClick={store.remove(p.id);if(edit?.id==p.id){edit=null;name="";url="";token=""}}){Text("삭제")}
                    }
                }
            }
        }
    }
    OutlinedTextField(name,{name=it},label={Text("서버 이름")},singleLine=true,enabled=edit==null)
    OutlinedTextField(url,{url=it},label={Text("Jellyfin HTTPS 서버")},singleLine=true,enabled=edit==null)
    OutlinedTextField(token,{token=it},label={Text(if(edit!=null)"갱신된 토큰" else "연결 토큰")},singleLine=true,visualTransformation=PasswordVisualTransformation())
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
        Button(onClick={
            try{
                if(edit!=null)store.renew(edit!!.id,token.trim()) else store.add(name,url,token.trim())
                edit=null;name="";url="";token="";message="개인 서버 설정 저장 완료"
            }catch(e:Exception){message=e.message ?: "설정 오류"}
        }){Text(if(edit==null)"서버 추가" else "토큰 갱신")}
        if(edit!=null)TextButton(onClick={edit=null;name="";url="";token=""}){Text("취소")}
    }
    if(message.isNotBlank())Text(message,style=MaterialTheme.typography.bodySmall)
}
