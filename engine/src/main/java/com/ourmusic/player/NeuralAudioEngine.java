package com.ourmusic.player;

import android.content.Context;
import android.net.Uri;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import java.io.*;
import java.nio.FloatBuffer;
import java.util.*;

/** CPU inference, user-selected local excerpts only. */
final class NeuralAudioEngine {
    private static final int FFT=4096,HOP=1024,BINS=2049;
    private static final OrtEnvironment ENV=OrtEnvironment.getEnvironment();

    private static OrtSession open(Context context,String model) throws Exception {
        File file=new File(context.getCacheDir(),model);
        if(!file.isFile()){
            File tmp=new File(context.getCacheDir(),model+".part");
            try(InputStream in=context.getAssets().open("models/"+model);
                OutputStream out=new FileOutputStream(tmp)){
                byte[] buf=new byte[65536];int n;
                while((n=in.read(buf))!=-1)out.write(buf,0,n);
            }
            if(!tmp.renameTo(file))throw new IOException("AI 모델 준비 실패");
        }
        try(OrtSession.SessionOptions opt=new OrtSession.SessionOptions()){
            opt.setIntraOpNumThreads(Math.min(4,Runtime.getRuntime().availableProcessors()));
            return ENV.createSession(file.getAbsolutePath(),opt);
        }
    }

    static String beat(Context context,Uri source)throws Exception{
        float[] samples=LocalPcmDecoder.decode(context,source,32000,1,30)[0];
        if(samples.length<32000*3)throw new IOException("3초 이상의 음원이 필요합니다.");
        try(OrtSession model=open(context,"beat-final0.onnx");
            OnnxTensor input=OnnxTensor.createTensor(ENV,FloatBuffer.wrap(samples),new long[]{samples.length});
            OrtSession.Result result=model.run(Collections.singletonMap("samples",input))){
            FloatBuffer b=((OnnxTensor)result.get("beat").orElseThrow()).getFloatBuffer();
            float[] logits=new float[b.remaining()];b.get(logits);
            ArrayList<Integer> peaks=new ArrayList<>();
            for(int i=6;i<logits.length-6;i++){
                if(logits[i]<=0)continue;
                boolean peak=true;
                for(int j=i-3;j<=i+3;j++)if(j!=i&&logits[j]>logits[i])peak=false;
                if(!peak)continue;
                if(!peaks.isEmpty()&&i-peaks.get(peaks.size()-1)<8){
                    int last=peaks.get(peaks.size()-1);
                    if(logits[i]>logits[last])peaks.set(peaks.size()-1,i);
                }else peaks.add(i);
            }
            ArrayList<Integer> intervals=new ArrayList<>();
            for(int i=1;i<peaks.size();i++){
                int d=peaks.get(i)-peaks.get(i-1);
                if(d>=12&&d<=75)intervals.add(d);
            }
            if(intervals.size()<3)return "AI 박자 추정 불충분";
            Collections.sort(intervals);
            double bpm=3000.0/intervals.get(intervals.size()/2);
            return String.format(Locale.KOREA,"AI 추정 %.1f BPM · 비트 %d개 · 최대 30초 분석",bpm,peaks.size());
        }
    }

    static void separate(Context context,Uri source,Uri output,boolean vocals)throws Exception{
        float[][] pcm=LocalPcmDecoder.decode(context,source,44100,2,30);
        int length=pcm[0].length;
        if(length<FFT)throw new IOException("음원이 너무 짧습니다.");
        // Limit the recurrent model's time dimension while retaining overlap context.
        int frames=length/HOP+1, block=160, contextFrames=24;
        float[][] reconstructed=new float[2][length];
        float[] norm=new float[length],window=new float[FFT];
        for(int i=0;i<FFT;i++)window[i]=(float)(0.5-0.5*Math.cos(2*Math.PI*i/FFT));
        try(OrtSession model=open(context,"umxhq-vocals.onnx")){
            for(int first=0;first<frames;first+=block){
                if(Thread.currentThread().isInterrupted())throw new IOException("취소");
                int last=Math.min(frames,first+block);
                int start=Math.max(0,first-contextFrames),end=Math.min(frames,last+contextFrames),n=end-start;
                float[] magnitude=new float[2*BINS*n];
                float[] real=new float[FFT],imag=new float[FFT];
                for(int ch=0;ch<2;ch++)for(int frame=start;frame<end;frame++){
                    spectrum(pcm[ch],frame,window,real,imag);
                    for(int k=0;k<BINS;k++)magnitude[(ch*BINS+k)*n+frame-start]=(float)Math.hypot(real[k],imag[k]);
                }
                try(OnnxTensor tensor=OnnxTensor.createTensor(ENV,FloatBuffer.wrap(magnitude),new long[]{1,2,BINS,n});
                    OrtSession.Result result=model.run(Collections.singletonMap("magnitude",tensor))){
                    FloatBuffer estimate=((OnnxTensor)result.get("vocals_magnitude").orElseThrow()).getFloatBuffer();
                    if(estimate.remaining()!=magnitude.length)throw new IOException("AI 출력 형식 불일치");
                    for(int ch=0;ch<2;ch++)for(int frame=first;frame<last;frame++){
                        spectrum(pcm[ch],frame,window,real,imag);
                        for(int k=0;k<BINS;k++){
                            int ix=(ch*BINS+k)*n+frame-start;
                            float mask=Math.max(0,Math.min(1,estimate.get(ix)/Math.max(1e-8f,magnitude[ix])));
                            if(!Float.isFinite(mask))mask=0;
                            if(!vocals)mask=1-mask;
                            real[k]*=mask;imag[k]*=mask;
                            if(k>0&&k<FFT/2){real[FFT-k]=real[k];imag[FFT-k]=-imag[k];}
                        }
                        fft(real,imag,true);
                        int offset=frame*HOP-FFT/2;
                        for(int i=0;i<FFT;i++){
                            int pos=offset+i;if(pos<0||pos>=length)continue;
                            reconstructed[ch][pos]+=real[i]*window[i];
                            if(ch==0)norm[pos]+=window[i]*window[i];
                        }
                    }
                }
            }
        }
        try(OutputStream raw=context.getContentResolver().openOutputStream(output,"wt")){
            if(raw==null)throw new IOException("출력 파일 열기 실패");
            BufferedOutputStream out=new BufferedOutputStream(raw,65536);
            long bytes=length*6L;
            tag(out,"RIFF");le(out,36+bytes,4);tag(out,"WAVEfmt ");le(out,16,4);
            le(out,1,2);le(out,2,2);le(out,44100,4);le(out,44100*6,4);le(out,6,2);le(out,24,2);tag(out,"data");le(out,bytes,4);
            for(int i=0;i<length;i++){
                if((i&4095)==0&&Thread.currentThread().isInterrupted())throw new IOException("취소");
                for(int ch=0;ch<2;ch++){
                    float value=reconstructed[ch][i]/Math.max(1e-8f,norm[i]);
                    le(out,Math.round(Math.max(-1,Math.min(1,value))*8388607),3);
                }
            }
            out.flush();
        }
    }
    private static void spectrum(float[] pcm,int frame,float[] window,float[] real,float[] imag){
        int offset=frame*HOP-FFT/2;
        for(int i=0;i<FFT;i++){
            int p=offset+i;
            if(p<0)p=-p;
            if(p>=pcm.length)p=2*pcm.length-2-p;
            real[i]=pcm[Math.max(0,Math.min(pcm.length-1,p))]*window[i];imag[i]=0;
        }
        fft(real,imag,false);
    }
    private static void fft(float[] re,float[] im,boolean inverse){
        int n=re.length;
        for(int i=1,j=0;i<n;i++){
            int bit=n>>1;
            while((j&bit)!=0){j^=bit;bit>>=1;}j^=bit;
            if(i<j){float t=re[i];re[i]=re[j];re[j]=t;t=im[i];im[i]=im[j];im[j]=t;}
        }
        for(int len=2;len<=n;len<<=1){
            double angle=(inverse?2:-2)*Math.PI/len;
            double a=Math.cos(angle),b=Math.sin(angle);
            for(int i=0;i<n;i+=len){
                double wr=1,wi=0;
                for(int j=0;j<len/2;j++){
                    int u=i+j,v=u+len/2;
                    float vr=(float)(re[v]*wr-im[v]*wi),vi=(float)(re[v]*wi+im[v]*wr);
                    re[v]=re[u]-vr;im[v]=im[u]-vi;re[u]+=vr;im[u]+=vi;
                    double nr=wr*a-wi*b;wi=wr*b+wi*a;wr=nr;
                }
            }
        }
        if(inverse)for(int i=0;i<n;i++){re[i]/=n;im[i]/=n;}
    }
    private static void tag(OutputStream out,String s)throws IOException{for(int i=0;i<s.length();i++)out.write(s.charAt(i));}
    private static void le(OutputStream out,long v,int n)throws IOException{for(int i=0;i<n;i++)out.write((int)(v>>(8*i))&255);}
    private NeuralAudioEngine(){}
}
