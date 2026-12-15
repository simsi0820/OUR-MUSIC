package com.ourmusic.player;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import com.google.android.gms.wearable.MessageEvent;
import com.google.android.gms.wearable.Wearable;
import com.google.android.gms.wearable.WearableListenerService;
import com.google.common.util.concurrent.ListenableFuture;
import java.nio.charset.StandardCharsets;

public final class WearControlService extends WearableListenerService {
    private static final String PREF="our_wear_control";
    private static final String PATH="/ourmusic/command", REPLY="/ourmusic/state";
    static void settings(Context c){
        boolean enabled=c.getSharedPreferences(PREF,Context.MODE_PRIVATE).getBoolean("enabled",false);
        new AlertDialog.Builder(c).setTitle("Wear OS 리모컨")
            .setMessage("동일 서명으로 설치한 Wear OS 앱에서 현재 OUR MUSIC 재생을 제어합니다. 기본 꺼짐. 켜면 연결된 워치에 곡명과 재생 상태가 표시됩니다. 음악 파일은 전송하지 않습니다.")
            .setPositiveButton(enabled?"연동 끄기":"연동 켜기",(d,w)->c.getSharedPreferences(PREF,Context.MODE_PRIVATE).edit().putBoolean("enabled",!enabled).apply())
            .setNegativeButton("닫기",null).show();
    }
    @Override public void onMessageReceived(MessageEvent event){
        if(!PATH.equals(event.getPath())||event.getData().length>16)return;
        String command=new String(event.getData(),StandardCharsets.UTF_8),node=event.getSourceNodeId();
        if(!("state".equals(command)||"play".equals(command)||"pause".equals(command)||"next".equals(command)||"prev".equals(command)))return;
        Context c=getApplicationContext();
        if(!c.getSharedPreferences(PREF,Context.MODE_PRIVATE).getBoolean("enabled",false)){reply(c,node,"휴대폰에서 연동을 먼저 켜세요.");return;}
        new Handler(Looper.getMainLooper()).post(()->{
            try{
                ListenableFuture<MediaController> future=new MediaController.Builder(c,new SessionToken(c,new ComponentName(c,PlaybackService.class))).buildAsync();
                future.addListener(()->{
                    MediaController ctl=null;
                    try{
                        ctl=future.get();
                        if(!c.getSharedPreferences(PREF,Context.MODE_PRIVATE).getBoolean("enabled",false)){reply(c,node,"연동 꺼짐");return;}
                        if(ctl.getMediaItemCount()==0){reply(c,node,"휴대폰에서 먼저 음악을 선택하세요.");return;}
                        if("play".equals(command)&&ctl.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))ctl.play();
                        if("pause".equals(command)&&ctl.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))ctl.pause();
                        if("next".equals(command)&&ctl.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))ctl.seekToNextMediaItem();
                        if("prev".equals(command)&&ctl.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))ctl.seekToPreviousMediaItem();
                        CharSequence title=ctl.getMediaMetadata().title;
                        reply(c,node,(title==null?"OUR MUSIC":title.toString())+"\n"+(ctl.getPlayWhenReady()?"재생 요청 상태":"일시정지 상태"));
                    }catch(Exception e){reply(c,node,"재생 연결 실패");}
                    finally{if(ctl!=null)ctl.release();}
                },c.getMainExecutor());
            }catch(Exception e){reply(c,node,"재생 연결 실패");}
        });
    }
    private static void reply(Context c,String node,String text){
        if(text.length()>256)text=text.substring(0,256);
        Wearable.getMessageClient(c).sendMessage(node,REPLY,text.getBytes(StandardCharsets.UTF_8));
    }
}
