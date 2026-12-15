package com.ourmusic.foundation

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun TidalAccountPanel(context:Context,account:TidalAccountManager,onConnect:(String)->Unit,onOfficialQobuz:()->Unit){
    var id by remember(account.clientId){mutableStateOf(account.clientId)}
    Text("TIDAL 계정 인증",style=MaterialTheme.typography.titleMedium)
    Text(account.status,style=MaterialTheme.typography.bodySmall)
    OutlinedTextField(id,{id=it},label={Text("OUR MUSIC용 TIDAL Client ID")},singleLine=true,enabled=!account.busy)
    Text("승인된 앱의 공개 Client ID를 사용하세요. 비밀번호, Client Secret 및 다른 앱에서 발급한 토큰은 입력하지 않습니다.",style=MaterialTheme.typography.bodySmall)
    Text("등록 리디렉션 URI: "+TidalOAuthPolicy.REDIRECT,style=MaterialTheme.typography.bodySmall)
    TextButton(onClick={
        val clipboard=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("OUR MUSIC TIDAL redirect",TidalOAuthPolicy.REDIRECT))
    }){Text("리디렉션 URI 복사")}
    Button(enabled=!account.busy,onClick={onConnect(id)}){Text(if(account.hasSession)"공식 계정 다시 연결" else "TIDAL 공식 로그인")}
    if(account.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(account.hasSession)Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
        TextButton(enabled=!account.busy,onClick={account.refresh(true)}){Text("세션 갱신")}
        TextButton(enabled=!account.busy,onClick={account.disconnect()}){Text("이 기기 연결 삭제")}
    }
    Text("인증은 user.read 권한을 요청합니다. 인증 성공은 전체 음원 재생 권한을 의미하지 않습니다.",style=MaterialTheme.typography.bodySmall)
    HorizontalDivider()
    Text("Qobuz 계정 인증",style=MaterialTheme.typography.titleMedium)
    Text("공식 제휴 인증 승인 필요 · 현재 앱 자체 계정 연결 미지원",style=MaterialTheme.typography.bodySmall)
    TextButton(onClick=onOfficialQobuz){Text("Qobuz 공식 앱/웹 열기")}
}
