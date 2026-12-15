package com.ourmusic.player;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SignalReportActivity extends Activity {
    private final ExecutorService work=Executors.newSingleThreadExecutor();
    private volatile boolean closed;
    private TextView status;
    private Button choose;
    private Wave wave;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(20*getResources().getDisplayMetrics().density);layout.setPadding(pad,pad,pad,pad);
        status=new TextView(this);status.setText("음원 검사 · 기기 파일 전용\n처음 최대 30초를 분석합니다. 원본 파일은 수정하지 않습니다.");
        layout.addView(status);
        wave=new Wave();layout.addView(wave,new LinearLayout.LayoutParams(-1,(int)(150*getResources().getDisplayMetrics().density)));
        choose=new Button(this);choose.setText("음원 선택");layout.addView(choose);
        choose.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"),71));
        Button back=new Button(this);back.setText("닫기");back.setOnClickListener(v->finish());layout.addView(back);
        setContentView(layout);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=71||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();if(!"content".equals(uri.getScheme()))return;
        choose.setEnabled(false);status.setText("분석 중…");wave.set(null);
        work.execute(()->{
            try{
                String metadata=metadata(uri);
                SignalReport report=SignalReport.analyze(LocalPcmDecoder.decode(this,uri,48000,2,30),192);
                String correlation=Double.isNaN(report.correlation)?"측정 불가":String.format(Locale.ROOT,"%.3f",report.correlation);
                String summary=metadata+String.format(Locale.ROOT,"\n분석 구간 %.2f초 · 48kHz 스테레오 변환\n샘플 피크 %.2f dBFS\nRMS %.2f dBFS\n풀스케일 도달 프레임 %d\n좌우 상관계수 %s\n※ LUFS, true peak, 실제 출력 음량 아님",report.frames/48000.0,SignalReport.db(report.peak),SignalReport.db(report.rms),report.clipped,correlation);
                runOnUiThread(()->{if(!closed){status.setText(summary);wave.set(report.envelope);choose.setEnabled(true);}});
            }catch(Exception e){runOnUiThread(()->{if(!closed){status.setText("지원되지 않는 음원 또는 분석 실패");choose.setEnabled(true);}});}
        });
    }
    private String metadata(Uri uri)throws Exception{
        MediaExtractor ex=new MediaExtractor();
        try{
            ex.setDataSource(this,uri,null);
            for(int i=0;i<ex.getTrackCount();i++){
                MediaFormat f=ex.getTrackFormat(i);String mime=f.getString(MediaFormat.KEY_MIME);
                if(mime!=null&&mime.startsWith("audio/"))return "원본 코덱: "+mime+"\n원본 샘플레이트: "+number(f,MediaFormat.KEY_SAMPLE_RATE)+" Hz\n원본 채널: "+number(f,MediaFormat.KEY_CHANNEL_COUNT)+"\n보고된 비트레이트: "+number(f,MediaFormat.KEY_BIT_RATE)+" bps";
            }
            throw new IllegalArgumentException("No audio");
        }finally{ex.release();}
    }
    private static String number(MediaFormat f,String key){try{return String.valueOf(f.getInteger(key));}catch(Exception e){return "알 수 없음";}}
    private final class Wave extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);private float[] env;
        Wave(){super(SignalReportActivity.this);setContentDescription("샘플 피크 파형");}
        void set(float[] value){env=value;invalidate();}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);c.drawColor(0xff16171b);
            float mid=getHeight()/2f;p.setColor(0xff555963);c.drawLine(0,mid,getWidth(),mid,p);
            if(env==null)return;
            p.setColor(0xff86c8ff);p.setStrokeWidth(Math.max(1f,getWidth()/(float)env.length*.65f));
            for(int i=0;i<env.length;i++){
                float x=(i+.5f)*getWidth()/env.length,h=Math.min(1,env[i])*mid*.9f;
                c.drawLine(x,mid-h,x,mid+h,p);
            }
        }
    }
    @Override protected void onDestroy(){closed=true;work.shutdownNow();super.onDestroy();}
}
