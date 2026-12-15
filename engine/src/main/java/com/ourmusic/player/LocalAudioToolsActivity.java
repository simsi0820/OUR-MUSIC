package com.ourmusic.player;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class LocalAudioToolsActivity extends Activity {
    private static final int DSF_INPUT=41, WAV_OUTPUT=42, BEAT_INPUT=43;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private TextView status;
    private Button convert, analyze;
    private ProgressBar progress;
    private Uri input;
    private volatile boolean cancelled;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(state!=null)input=state.getParcelable("input");
        LinearLayout layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding=(int)(20*getResources().getDisplayMetrics().density);
        layout.setPadding(padding,padding,padding,padding);
        status=new TextView(this);
        status.setText("기기 음악 도구 · 오프라인 처리\nDSF → 24bit/88.2kHz WAV 변환 또는 BPM 추정");
        layout.addView(status);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);layout.addView(progress);
        convert=new Button(this);convert.setText("DSF 파일 선택");
        convert.setOnClickListener(v->pick(DSF_INPUT,"*/*"));layout.addView(convert);
        analyze=new Button(this);analyze.setText("기기 음악 BPM 분석");
        analyze.setOnClickListener(v->pick(BEAT_INPUT,"audio/*"));layout.addView(analyze);
        Button close=new Button(this);close.setText("닫기");close.setOnClickListener(v->finish());layout.addView(close);
        setContentView(layout);
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putParcelable("input",input);}
    private void pick(int request,String type){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type);
        startActivityForResult(i,request);
    }
    private void busy(boolean value){convert.setEnabled(!value);analyze.setEnabled(!value);}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(request==DSF_INPUT){
            input=data.getData();
            Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("audio/wav").putExtra(Intent.EXTRA_TITLE,"OUR-MUSIC-DSD.wav");
            startActivityForResult(i,WAV_OUTPUT);
        }else if(request==WAV_OUTPUT&&input!=null){
            Uri src=input,dest=data.getData();
            if(src.equals(dest)){status.setText("입력과 출력은 다른 파일이어야 합니다.");return;}
            busy(true);progress.setProgress(0);status.setText("DSF 변환 중…");
            worker.execute(()->{
                try(InputStream in=getContentResolver().openInputStream(src);
                    OutputStream out=getContentResolver().openOutputStream(dest,"wt")){
                    if(in==null||out==null)throw new IOException("파일을 열 수 없습니다.");
                    DsfConverter.convert(in,out,p->{if(cancelled||Thread.currentThread().isInterrupted())throw new IOException("취소");
                        runOnUiThread(()->{if(!cancelled)progress.setProgress(p);});});
                    done("변환 완료 · 저장한 WAV를 보관함에서 가져와 재생하세요.");
                }catch(Exception e){done("변환 실패 · 출력 파일이 불완전할 수 있습니다. "+e.getMessage());}
            });
        }else if(request==BEAT_INPUT){
            Uri uri=data.getData();
            busy(true);progress.setProgress(0);status.setText("BPM 분석 중…");
            worker.execute(()->{
                try{int bpm=LocalBeatAnalyzer.estimate(this,uri);
                    done(bpm>0?"추정 BPM: "+bpm+" · 신호 처리 기반 추정값":"박자를 안정적으로 추정하지 못했습니다.");
                }catch(Exception e){done("분석 실패 · "+e.getMessage());}
            });
        }
    }
    private void done(String text){runOnUiThread(()->{if(!cancelled){busy(false);status.setText(text);progress.setProgress(100);}});}
    @Override protected void onDestroy(){cancelled=true;worker.shutdownNow();super.onDestroy();}
}
