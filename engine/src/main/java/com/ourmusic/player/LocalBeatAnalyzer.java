package com.ourmusic.player;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;

final class LocalBeatAnalyzer {
    static int estimate(Context context, Uri uri) throws IOException {
        MediaExtractor extractor=new MediaExtractor();
        MediaCodec decoder=null;
        try {
            extractor.setDataSource(context,uri,null);
            MediaFormat format=null;
            for(int i=0;i<extractor.getTrackCount();i++){
                MediaFormat f=extractor.getTrackFormat(i);
                String mime=f.getString(MediaFormat.KEY_MIME);
                if(mime!=null&&mime.startsWith("audio/")){extractor.selectTrack(i);format=f;break;}
            }
            if(format==null)throw new IOException("오디오 트랙이 없습니다.");
            decoder=MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            decoder.configure(format,null,null,0);decoder.start();
            int rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            int encoding=AudioFormat.ENCODING_PCM_16BIT;
            ArrayList<Double> energy=new ArrayList<>();
            double sum=0;int count=0;
            boolean inputDone=false,outputDone=false;
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            long deadline=android.os.SystemClock.elapsedRealtime()+60000;
            while(!outputDone&&energy.size()<9000){
                if(Thread.currentThread().isInterrupted()||android.os.SystemClock.elapsedRealtime()>deadline)
                    throw new IOException("분석 시간 초과 또는 취소");
                if(!inputDone){
                    int i=decoder.dequeueInputBuffer(5000);
                    if(i>=0){
                        ByteBuffer b=decoder.getInputBuffer(i);
                        if(b==null)throw new IOException("디코더 입력 오류");
                        b.clear();int n=extractor.readSampleData(b,0);
                        long t=extractor.getSampleTime();
                        if(n<0||t>90_000_000L){decoder.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true;}
                        else{decoder.queueInputBuffer(i,0,n,t,0);extractor.advance();}
                    }
                }
                int o=decoder.dequeueOutputBuffer(info,5000);
                if(o==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    MediaFormat f=decoder.getOutputFormat();
                    rate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    channels=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    encoding=f.containsKey(MediaFormat.KEY_PCM_ENCODING)?f.getInteger(MediaFormat.KEY_PCM_ENCODING):AudioFormat.ENCODING_PCM_16BIT;
                    energy.clear();sum=0;count=0;
                }else if(o>=0){
                    ByteBuffer b=decoder.getOutputBuffer(o);
                    int width=encoding==AudioFormat.ENCODING_PCM_FLOAT?4:2;
                    if(encoding!=AudioFormat.ENCODING_PCM_FLOAT&&encoding!=AudioFormat.ENCODING_PCM_16BIT)
                        throw new IOException("지원하지 않는 PCM 형식");
                    if(b!=null&&channels>0&&rate>0){
                        b.order(ByteOrder.nativeOrder());b.position(info.offset);b.limit(info.offset+info.size);
                        while(b.remaining()>=width*channels&&energy.size()<9000){
                            double frame=0;
                            for(int c=0;c<channels;c++){
                                double v=width==4?b.getFloat():b.getShort()/32768.0;
                                frame+=v*v;
                            }
                            sum+=frame/channels;
                            if(++count>=Math.max(1,rate/100)){energy.add(Math.log1p(100*sum/count));sum=0;count=0;}
                        }
                    }
                    outputDone=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                    decoder.releaseOutputBuffer(o,false);
                }
            }
            return tempo(energy);
        }finally{
            if(decoder!=null){try{decoder.stop();}catch(RuntimeException ignored){}decoder.release();}
            extractor.release();
        }
    }
    private static int tempo(ArrayList<Double> e){
        if(e.size()<1000)return 0;
        double[] onset=new double[e.size()];
        double mean=0;
        for(int i=1;i<e.size();i++){onset[i]=Math.max(0,e.get(i)-e.get(i-1));mean+=onset[i];}
        mean/=onset.length;
        if(mean<0.00001)return 0;
        for(int i=0;i<onset.length;i++)onset[i]-=mean;
        int best=0;double score=0;
        // 100 energy windows/second: compare periods for 60–200 BPM.
        for(int lag=30;lag<=100;lag++){
            double xy=0,xx=0,yy=0;
            for(int i=lag;i<onset.length;i++){double a=onset[i],b=onset[i-lag];xy+=a*b;xx+=a*a;yy+=b*b;}
            double correlation=xy/Math.sqrt(Math.max(1e-12,xx*yy));
            if(correlation>score){score=correlation;best=lag;}
        }
        return best==0||score<0.12?0:(int)Math.round(6000.0/best);
    }
    private LocalBeatAnalyzer(){}
}
