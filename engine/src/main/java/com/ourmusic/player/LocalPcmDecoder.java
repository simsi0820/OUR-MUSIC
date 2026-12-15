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
import java.util.Arrays;

/** Decode a bounded local excerpt; no remote content is fetched. */
final class LocalPcmDecoder {
    static float[][] decode(Context context, Uri uri, int targetRate, int targetChannels, int seconds) throws IOException {
        if (!"content".equals(uri.getScheme()) || seconds < 1 || seconds > 30 ||
            (targetChannels != 1 && targetChannels != 2)) throw new IOException("Invalid local audio request");
        MediaExtractor ex = new MediaExtractor();
        MediaCodec decoder = null;
        float[][] pcm = new float[targetChannels][targetRate * seconds];
        int written = 0, inputRate = 0, channels = 0;
        int encoding = AudioFormat.ENCODING_PCM_16BIT;
        long sourceFrames = 0;
        double nextSource = 0;
        float[] previous = new float[targetChannels], current = new float[targetChannels];
        try {
            ex.setDataSource(context, uri, null);
            MediaFormat format = null;
            for (int i=0;i<ex.getTrackCount();i++) {
                MediaFormat f=ex.getTrackFormat(i);
                String mime=f.getString(MediaFormat.KEY_MIME);
                if(mime!=null && mime.startsWith("audio/")) { ex.selectTrack(i);format=f;break; }
            }
            if(format==null) throw new IOException("오디오 트랙 없음");
            inputRate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            decoder=MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            decoder.configure(format,null,null,0);decoder.start();
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            boolean inEnd=false,outEnd=false;
            long deadline=android.os.SystemClock.elapsedRealtime()+90000;
            while(!outEnd && written<pcm[0].length){
                if(Thread.currentThread().isInterrupted() || android.os.SystemClock.elapsedRealtime()>deadline)
                    throw new IOException("디코딩 시간 초과 또는 취소");
                if(!inEnd){
                    int i=decoder.dequeueInputBuffer(5000);
                    if(i>=0){
                        ByteBuffer b=decoder.getInputBuffer(i);
                        if(b==null)throw new IOException("디코더 입력 오류");
                        b.clear();int n=ex.readSampleData(b,0);
                        if(n<0){decoder.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inEnd=true;}
                        else{decoder.queueInputBuffer(i,0,n,ex.getSampleTime(),0);ex.advance();}
                    }
                }
                int index=decoder.dequeueOutputBuffer(info,5000);
                if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    MediaFormat f=decoder.getOutputFormat();
                    inputRate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    channels=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    encoding=f.containsKey(MediaFormat.KEY_PCM_ENCODING)?f.getInteger(MediaFormat.KEY_PCM_ENCODING):AudioFormat.ENCODING_PCM_16BIT;
                    if(written>0)throw new IOException("오디오 형식 중간 변경");
                }else if(index>=0){
                    ByteBuffer b=decoder.getOutputBuffer(index);
                    int width=encoding==AudioFormat.ENCODING_PCM_FLOAT?4:2;
                    if(encoding!=AudioFormat.ENCODING_PCM_FLOAT&&encoding!=AudioFormat.ENCODING_PCM_16BIT)
                        throw new IOException("지원되지 않는 PCM 형식");
                    if(channels<1||channels>8||inputRate<8000||inputRate>384000)throw new IOException("지원되지 않는 오디오 형식");
                    if(b!=null){
                        b.order(ByteOrder.nativeOrder());b.position(info.offset);b.limit(info.offset+info.size);
                        while(b.remaining()>=channels*width && written<pcm[0].length){
                            float left=0,right=0,total=0;
                            for(int ch=0;ch<channels;ch++){
                                float v=width==4?b.getFloat():b.getShort()/32768f;
                                if(!Float.isFinite(v))v=0;
                                if(ch==0)left=v;if(ch==1)right=v;total+=v;
                            }
                            if(targetChannels==1)current[0]=total/channels;
                            else{current[0]=channels>2?total/channels:left;current[1]=channels>2?total/channels:channels==1?left:right;}
                            if(sourceFrames==0){
                                for(int c=0;c<targetChannels;c++)previous[c]=current[c];
                            }
                            while(nextSource<=sourceFrames && written<pcm[0].length){
                                float frac=sourceFrames==0?1f:(float)(nextSource-(sourceFrames-1));
                                frac=Math.max(0f,Math.min(1f,frac));
                                for(int c=0;c<targetChannels;c++)pcm[c][written]=previous[c]+(current[c]-previous[c])*frac;
                                written++;nextSource+=inputRate/(double)targetRate;
                            }
                            System.arraycopy(current,0,previous,0,targetChannels);sourceFrames++;
                        }
                    }
                    outEnd=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                    decoder.releaseOutputBuffer(index,false);
                }
            }
            if(written==0)throw new IOException("디코딩된 음원이 없습니다.");
            for(int c=0;c<targetChannels;c++)pcm[c]=Arrays.copyOf(pcm[c],written);
            return pcm;
        }finally{
            if(decoder!=null){try{decoder.stop();}catch(RuntimeException ignored){}decoder.release();}
            ex.release();
        }
    }
    private LocalPcmDecoder(){}
}
