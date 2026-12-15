package com.ourmusic.player;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class NeuralAudioActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private TextView status;
    private Button beat,vocals,backing;
    private Uri input;
    private boolean vocalMode;
    private volatile boolean closed;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(state!=null){input=state.getParcelable("input");vocalMode=state.getBoolean("vocalMode");}
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(20*getResources().getDisplayMetrics().density);layout.setPadding(p,p,p,p);
        status=new TextView(this);status.setText("AI 음악 연구실 · 기기 파일만 사용\nBeat This! 박자 분석 / Open-Unmix 보컬·반주 추출\n현재 최대 30초 미리보기. 인터넷으로 음원을 보내지 않습니다.");
        layout.addView(status);
        beat=new Button(this);beat.setText("AI BPM 분석");beat.setOnClickListener(v->pick(81));layout.addView(beat);
        vocals=new Button(this);vocals.setText("AI 보컬 추출 · WAV");vocals.setOnClickListener(v->{vocalMode=true;pick(82);});layout.addView(vocals);
        backing=new Button(this);backing.setText("AI 반주 추출 · WAV");backing.setOnClickListener(v->{vocalMode=false;pick(82);});layout.addView(backing);
        Button close=new Button(this);close.setText("닫기");close.setOnClickListener(v->finish());layout.addView(close);
        setContentView(layout);
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putParcelable("input",input);b.putBoolean("vocalMode",vocalMode);}
    private void pick(int request){startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"),request);}
    private void busy(boolean on){beat.setEnabled(!on);vocals.setEnabled(!on);backing.setEnabled(!on);}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        if(request==81){
            busy(true);status.setText("AI 모델 실행 중…");
            worker.execute(()->{try{done(NeuralAudioEngine.beat(this,uri));}catch(Exception|LinkageError e){done("AI 분석 실패 · "+e.getMessage());}});
        }else if(request==82){
            input=uri;
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/wav")
                .putExtra(Intent.EXTRA_TITLE,vocalMode?"OUR-MUSIC-vocals.wav":"OUR-MUSIC-instrumental.wav"),83);
        }else if(request==83&&input!=null){
            Uri src=input,dest=uri;
            if(src.equals(dest)){status.setText("입력과 출력 파일을 다르게 선택하세요.");return;}
            boolean mode=vocalMode;busy(true);status.setText("AI 음원 분리 중…");
            worker.execute(()->{try{NeuralAudioEngine.separate(this,src,dest,mode);done("AI 추출 완료 · 첫 30초 이내의 WAV를 보관함에 추가해 재생하세요.");}
                catch(Exception|LinkageError e){done("AI 추출 실패 · "+e.getMessage());}});
        }
    }
    private void done(String message){runOnUiThread(()->{if(!closed){status.setText(message);busy(false);}});}
    @Override protected void onDestroy(){closed=true;worker.shutdownNow();super.onDestroy();}
}
