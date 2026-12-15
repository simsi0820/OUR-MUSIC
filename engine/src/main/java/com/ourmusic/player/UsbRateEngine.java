package com.ourmusic.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioDeviceCallback;
import android.media.AudioManager;
import android.media.AudioMixerAttributes;
import android.os.Build;
import android.os.Handler;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;

/** Optional Android 14+ USB sample-rate preference; retains normal platform volume controls. */
@UnstableApi
final class UsbRateEngine implements Player.Listener, SharedPreferences.OnSharedPreferenceChangeListener {
    static volatile String status="USB 샘플레이트 설정: 미적용";
    private final AudioManager audio;
    private final AudioAttributes attributes=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    private final ExoPlayer player;
    private final SharedPreferences prefs;
    private AudioDeviceInfo device;
    private AudioMixerAttributes chosen;
    private final boolean studio;
    private final AudioDeviceCallback callback=new AudioDeviceCallback(){
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d){refresh();}
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d){refresh();}
    };
    UsbRateEngine(Context c,ExoPlayer player){
        this.player=player;studio=StudioAudioSettings.enabled(c);
        audio=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
        prefs=c.getSharedPreferences(StudioAudioSettings.PREF,Context.MODE_PRIVATE);
        if(Build.VERSION.SDK_INT>=34&&audio!=null){audio.registerAudioDeviceCallback(callback,new Handler(player.getApplicationLooper()));}
        player.addListener(this);prefs.registerOnSharedPreferenceChangeListener(this);refresh();
    }
    @Override public void onTracksChanged(Tracks tracks){refresh();}
    @Override public void onPlayWhenReadyChanged(boolean ready,int reason){refresh();}
    @Override public void onSharedPreferenceChanged(SharedPreferences p,String key){if("usb_match".equals(key))refresh();}
    private void clear(){
        if(Build.VERSION.SDK_INT>=34&&device!=null&&audio!=null){try{audio.clearPreferredMixerAttributes(attributes,device);}catch(RuntimeException ignored){}}
        device=null;chosen=null;
    }
    private void refresh(){
        if(Build.VERSION.SDK_INT<34||audio==null||studio||!prefs.getBoolean("usb_match",false)||!player.getPlayWhenReady()){
            clear();status="USB 샘플레이트 우선: 미적용";return;
        }
        try{
            Format source=null;
            for(Tracks.Group g:player.getCurrentTracks().getGroups())if(g.getType()==C.TRACK_TYPE_AUDIO)
                for(int i=0;i<g.length;i++)if(g.isTrackSelected(i)){source=g.getTrackFormat(i);break;}
            if(source==null||source.sampleRate<=0||source.channelCount<=0){clear();status="USB 샘플레이트: 음원 정보 대기";return;}
            AudioDeviceInfo selected=null;AudioMixerAttributes candidate=null;
            for(AudioDeviceInfo d:audio.getAudioDevicesForAttributes(attributes)){
                int t=d.getType();
                if(t!=AudioDeviceInfo.TYPE_USB_DEVICE&&t!=AudioDeviceInfo.TYPE_USB_HEADSET&&t!=AudioDeviceInfo.TYPE_USB_ACCESSORY)continue;
                for(AudioMixerAttributes m:audio.getSupportedMixerAttributes(d)){
                    android.media.AudioFormat f=m.getFormat();
                    if(m.getMixerBehavior()!=AudioMixerAttributes.MIXER_BEHAVIOR_DEFAULT||f.getSampleRate()!=source.sampleRate||f.getChannelCount()!=source.channelCount)continue;
                    if(candidate==null||priority(f.getEncoding())>priority(candidate.getFormat().getEncoding())){selected=d;candidate=m;}
                }
            }
            if(candidate==null){clear();status="USB: "+source.sampleRate+" Hz 일치 믹서 없음 · 시스템 출력";return;}
            if(device!=null&&device.getId()==selected.getId()&&candidate.equals(chosen))return;
            clear();
            if(audio.setPreferredMixerAttributes(attributes,selected,candidate)){
                device=selected;chosen=candidate;status="USB 믹서 요청 승인: "+candidate.getFormat().getSampleRate()+" Hz · PCM 인코딩 "+candidate.getFormat().getEncoding()+" (실제 출력 검증 아님)";
            }else status="USB 믹서 요청 거절 · 시스템 출력";
        }catch(RuntimeException e){clear();status="USB 믹서 설정 불가 · 시스템 출력";}
    }
    private static int priority(int e){
        if(e==android.media.AudioFormat.ENCODING_PCM_32BIT||e==android.media.AudioFormat.ENCODING_PCM_FLOAT)return 3;
        if(e==android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED)return 2;
        return e==android.media.AudioFormat.ENCODING_PCM_16BIT?1:0;
    }
    void release(){
        prefs.unregisterOnSharedPreferenceChangeListener(this);player.removeListener(this);
        if(Build.VERSION.SDK_INT>=34&&audio!=null)audio.unregisterAudioDeviceCallback(callback);
        clear();status="USB 샘플레이트 설정: 미적용";
    }
}
