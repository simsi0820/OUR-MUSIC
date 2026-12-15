package com.ourmusic.player;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class NativeAudioToolsActivity extends Activity {
    private static final int INPUT=91, OUTPUT=92;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile boolean closed;
    private TextView status;
    private Button choose;
    private Uri input;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(state!=null)input=state.getParcelable("input");
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(20*getResources().getDisplayMetrics().density);layout.setPadding(pad,pad,pad,pad);
        status=new TextView(this);
        status.setText(NativeAudioBridge.AVAILABLE?"FFmpeg "+NativeAudioBridge.version()+" · 로컬 음원 변환\nDSF/DFF/DST 등 지원되는 모노·스테레오 음원을 24bit PCM WAV로 저장합니다. 최대 192kHz, 원본 DSD 직접 출력 아님.":"이 CPU용 FFmpeg 모듈이 없습니다.");
        layout.addView(status);
        choose=new Button(this);choose.setText("로컬 파일 선택");choose.setEnabled(NativeAudioBridge.AVAILABLE);layout.addView(choose);
        choose.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),INPUT));
        Button back=new Button(this);back.setText("닫기");back.setOnClickListener(v->finish());layout.addView(back);
        setContentView(layout);
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putParcelable("input",input);}
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri u=data.getData();if(!"content".equals(u.getScheme()))return;
        if(req==INPUT){
            input=u;startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/wav").putExtra(Intent.EXTRA_TITLE,"OUR-MUSIC-24bit.wav"),OUTPUT);
        }else if(req==OUTPUT&&input!=null&&!input.equals(u)){
            Uri src=input;choose.setEnabled(false);status.setText("변환 중 · 임시 저장공간을 사용합니다.");
            worker.execute(()->runConversion(src,u));
        }
    }
    private void runConversion(Uri src,Uri dest){
        File in=null,out=null;
        try{
            in=File.createTempFile("our-audio-",".input",getCacheDir());
            out=File.createTempFile("our-audio-",".wav",getCacheDir());
            try(InputStream a=getContentResolver().openInputStream(src);OutputStream b=new FileOutputStream(in)){
                copy(a,b,512L*1024*1024);
            }
            if(closed)return;
            String error=NativeAudioBridge.convert(in.getAbsolutePath(),out.getAbsolutePath());
            if(error!=null)throw new IOException(error);
            if(closed)return;
            try(InputStream a=new FileInputStream(out);OutputStream b=getContentResolver().openOutputStream(dest,"wt")){
                copy(a,b,1024L*1024*1024+44);
            }
            show("변환 완료 · 보관함에서 WAV를 추가해 재생할 수 있습니다.");
        }catch(Exception e){show("변환 실패 · 출력 파일이 비어 있거나 불완전할 수 있습니다. "+e.getMessage());}
        finally{if(in!=null)in.delete();if(out!=null)out.delete();}
    }
    private void copy(InputStream in,OutputStream out,long cap)throws IOException{
        if(in==null||out==null)throw new IOException("파일 열기 실패");
        byte[] b=new byte[65536];long n=0;
        for(int k;(k=in.read(b))!=-1;){if(closed||Thread.currentThread().isInterrupted())throw new IOException("취소");n+=k;if(n>cap)throw new IOException("파일 크기 한도");out.write(b,0,k);}
    }
    private void show(String s){runOnUiThread(()->{if(!closed){status.setText(s);choose.setEnabled(NativeAudioBridge.AVAILABLE);}});}
    @Override protected void onDestroy(){closed=true;worker.shutdownNow();super.onDestroy();}
}
