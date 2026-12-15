package com.ourmusic.player;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Arrays;

final class StudioAudioSettings {
    static final String PREF="our_studio_audio";
    static boolean enabled(Context c){return c.getSharedPreferences(PREF,Context.MODE_PRIVATE).getBoolean("studio",false);}

    private static SeekBar slider(Context c,LinearLayout box,String title,int min,int max,int value,String unit){
        TextView label=new TextView(c);box.addView(label);
        SeekBar bar=new SeekBar(c);bar.setMax(max-min);bar.setProgress(Math.max(0,Math.min(max-min,value-min)));
        label.setText(title+"  "+(bar.getProgress()+min)+unit);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int p,boolean user){label.setText(title+"  "+(p+min)+unit);}
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
        });box.addView(bar);return bar;
    }
    private static CheckBox check(Context c,LinearLayout box,String title,boolean value){
        CheckBox b=new CheckBox(c);b.setText(title);b.setChecked(value);box.addView(b);return b;
    }
    static void show(Context c){
        SharedPreferences p=c.getSharedPreferences(PREF,Context.MODE_PRIVATE);
        LinearLayout box=new LinearLayout(c);box.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(20*c.getResources().getDisplayMetrics().density);box.setPadding(pad,pad,pad,pad);
        TextView info=new TextView(c);info.setText("Hi-Res 우선: 지원되는 경우 32-bit float PCM. 스튜디오 DSP: 16-bit PCM 처리 경로, 모노/스테레오 전용. 모드 변경은 앱 완전 종료 후 다시 시작할 때 반영됩니다. 실제 기기 출력은 Android 및 연결 장치에 따라 달라집니다.");
        box.addView(info);
        CheckBox studio=check(c,box,"스튜디오 DSP 모드",p.getBoolean("studio",false));
        SeekBar[] bands=new SeekBar[StudioDsp.BANDS.length];
        for(int i=0;i<bands.length;i++)bands[i]=slider(c,box,StudioDsp.BANDS[i]+" Hz",-12,6,p.getInt("band"+i,0)," dB");
        SeekBar width=slider(c,box,"스테레오 폭",0,100,p.getInt("width",100),"%");
        CheckBox usb=check(c,box,"USB DAC · 원본 샘플레이트 우선 (호환 기기)",p.getBoolean("usb_match",false));
        SeekBar pre=slider(c,box,"프리앰프",-18,0,p.getInt("preamp",0)," dB");
        SeekBar bal=slider(c,box,"좌우 밸런스",-100,100,p.getInt("balance",0),"%");
        SeekBar cross=slider(c,box,"헤드폰 크로스피드",0,30,p.getInt("crossfeed",0),"%");
        CheckBox mono=check(c,box,"모노 합성",p.getBoolean("mono",false));
        CheckBox limit=check(c,box,"샘플 피크 리미터 (-1 dBFS)",p.getBoolean("limiter",true));
        CheckBox rg=check(c,box,"ReplayGain · 태그 기반 음량 평준화 (감쇠만)",p.getBoolean("replaygain",false));
        CheckBox album=check(c,box,"ReplayGain 앨범 기준 우선",p.getBoolean("replaygain_album",false));
        ScrollView scroll=new ScrollView(c);scroll.addView(box);
        new AlertDialog.Builder(c).setTitle("OUR MUSIC · Studio Audio").setView(scroll)
            .setPositiveButton("저장",(d,w)->{
                SharedPreferences.Editor e=p.edit().putBoolean("studio",studio.isChecked())
                  .putInt("width",width.getProgress()).putBoolean("usb_match",usb.isChecked())
                  .putInt("preamp",pre.getProgress()-18).putInt("balance",bal.getProgress()-100)
                  .putInt("crossfeed",cross.getProgress()).putBoolean("mono",mono.isChecked())
                  .putBoolean("limiter",limit.isChecked()).putBoolean("replaygain",rg.isChecked()).putBoolean("replaygain_album",album.isChecked());
                for(int i=0;i<bands.length;i++)e.putInt("band"+i,bands[i].getProgress()-12);
                e.apply();
            }).setNeutralButton("초기화",(d,w)->p.edit().clear().apply()).setNegativeButton("닫기",null).show();
    }
    static void report(Context c){
        AudioManager audio=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
        StringBuilder b=new StringBuilder("현재 설정: ").append(enabled(c)?"Studio DSP":"Hi-Res 우선").append("\n");
        b.append(UsbRateEngine.status).append("\n\n");
        b.append("아래 값은 Android가 보고한 연결 장치의 지원 목록입니다. 현재 실제 출력 포맷이나 비트퍼펙트를 증명하지 않습니다.\n\n");
        if(audio!=null)for(AudioDeviceInfo d:audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)){
            b.append(d.getProductName()).append(" · type ").append(d.getType()).append('\n');
            int[] rates=d.getSampleRates(), channels=d.getChannelCounts(), enc=d.getEncodings();
            b.append("샘플레이트: ").append(rates.length==0?"시스템 협상":Arrays.toString(rates)).append("\n");
            b.append("채널: ").append(channels.length==0?"시스템 협상":Arrays.toString(channels)).append("\n");
            b.append("인코딩 ID: ").append(enc.length==0?"시스템 협상":Arrays.toString(enc)).append("\n\n");
        }
        new AlertDialog.Builder(c).setTitle("오디오 출력 장치 진단").setMessage(b.toString()).setPositiveButton("닫기",null).show();
    }
    private StudioAudioSettings(){}
}
