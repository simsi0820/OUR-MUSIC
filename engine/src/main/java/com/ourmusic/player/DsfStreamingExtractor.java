package com.ourmusic.player;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.ParsableByteArray;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorInput;
import androidx.media3.extractor.ExtractorOutput;
import androidx.media3.extractor.PositionHolder;
import androidx.media3.extractor.SeekMap;
import androidx.media3.extractor.SeekPoint;
import androidx.media3.extractor.TrackOutput;
import java.io.IOException;
import java.util.Arrays;

/** Stream local DSF as 24-bit PCM without an intermediate WAV file.
 *  This is DSD-to-PCM conversion, not native DSD/DoP output.
 */
@UnstableApi
final class DsfStreamingExtractor implements Extractor {
    private static final int BLOCK=4096, PCM_RATE=88200, HEADER=92;
    private ExtractorOutput output;
    private TrackOutput track;
    private boolean initialized;
    private int channels, ratio, bytesPerFrame, history, groupFrames;
    private long totalFrames, groups, group, frames;
    private int cursor;
    private byte[][] input;
    private int[][] ring;
    private float[][] lut;
    private byte[] pcm;

    @Override public boolean sniff(ExtractorInput in)throws IOException{
        byte[] b=new byte[12];
        try{return in.peekFully(b,0,b.length,true)&&tag(b,0,"DSD ")&&u64(b,4)==28;}
        catch(java.io.EOFException|IllegalArgumentException e){return false;}
        finally{in.resetPeekPosition();}
    }
    @Override public void init(ExtractorOutput out){output=out;track=out.track(0,C.TRACK_TYPE_AUDIO);}
    @Override public int read(ExtractorInput in,PositionHolder seek)throws IOException{
        if(!initialized){
            if(in.getPosition()!=0)throw new IOException("DSF header unavailable");
            parse(in);
            return RESULT_CONTINUE;
        }
        if(group>=groups||frames>=totalFrames)return RESULT_END_OF_INPUT;
        for(int c=0;c<channels;c++)in.readFully(input[c],0,BLOCK);
        int count=(int)Math.min(groupFrames,totalFrames-frames),p=0;
        for(int f=0;f<count;f++){
            for(int b=0;b<bytesPerFrame;b++){
                for(int c=0;c<channels;c++)ring[c][cursor]=input[c][f*bytesPerFrame+b]&255;
                cursor=(cursor+1)%history;
            }
            for(int c=0;c<channels;c++){
                double value=0;int at=cursor;
                for(int k=0;k<history;k++){
                    value+=lut[k][ring[c][at]];
                    if(++at==history)at=0;
                }
                int v=(int)Math.round(Math.max(-1,Math.min(1,value*0.8))*8388607);
                pcm[p++]=(byte)v;pcm[p++]=(byte)(v>>8);pcm[p++]=(byte)(v>>16);
            }
        }
        track.sampleData(new ParsableByteArray(pcm,p),p);
        track.sampleMetadata(frames*1000000L/PCM_RATE,C.BUFFER_FLAG_KEY_FRAME,p,0,null);
        frames+=count;group++;
        return RESULT_CONTINUE;
    }
    private void parse(ExtractorInput in)throws IOException{
        byte[] h=new byte[HEADER];in.readFully(h,0,h.length);
        if(!tag(h,0,"DSD ")||u64(h,4)!=28||!tag(h,28,"fmt ")||u64(h,32)!=52
            ||u32(h,40)!=1||u32(h,44)!=0||!tag(h,80,"data"))throw new IOException("Invalid DSF header");
        channels=(int)u32(h,52);int rate=(int)u32(h,56),order=(int)u32(h,60);
        long samples=u64(h,64),payload=u64(h,84)-12;
        if(channels<1||channels>2||u32(h,72)!=BLOCK||(order!=1&&order!=8)
            ||(rate!=2822400&&rate!=5644800&&rate!=11289600)||samples<rate||payload<0)
            throw new IOException("Unsupported DSF format");
        ratio=rate/PCM_RATE;bytesPerFrame=ratio/8;groupFrames=BLOCK/bytesPerFrame;
        totalFrames=samples/ratio;
        if(totalFrames>Long.MAX_VALUE/1000000L)throw new IOException("DSF too long");
        long channelBytes=samples/8+(samples%8==0?0:1);
        groups=channelBytes/BLOCK+(channelBytes%BLOCK==0?0:1);
        if(groups>Long.MAX_VALUE/(BLOCK*channels)||payload<groups*BLOCK*channels
            ||(in.getLength()!=C.LENGTH_UNSET&&groups*BLOCK*channels>in.getLength()-HEADER))
            throw new IOException("Truncated DSF");
        history=ratio*16/8;
        int taps=history*8;double[] hcoef=new double[taps];double sum=0,fc=35000.0/rate;
        for(int i=0;i<taps;i++){
            double x=i-(taps-1)/2.0;
            double sinc=x==0?2*fc:Math.sin(2*Math.PI*fc*x)/(Math.PI*x);
            double window=0.42-0.5*Math.cos(2*Math.PI*i/(taps-1))+0.08*Math.cos(4*Math.PI*i/(taps-1));
            hcoef[i]=sinc*window;sum+=hcoef[i];
        }
        lut=new float[history][256];
        for(int j=0;j<history;j++)for(int v=0;v<256;v++){
            double value=0;
            for(int b=0;b<8;b++){
                int shift=order==1?b:7-b;
                value+=(((v>>shift)&1)==1?1:-1)*hcoef[j*8+b]/sum;
            }
            lut[j][v]=(float)value;
        }
        input=new byte[channels][BLOCK];ring=new int[channels][history];pcm=new byte[groupFrames*channels*3];
        resetFilter();group=0;frames=0;initialized=true;
        track.format(new Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setChannelCount(channels).setSampleRate(PCM_RATE).setPcmEncoding(C.ENCODING_PCM_24BIT).build());
        output.endTracks();
        final long duration=totalFrames*1000000L/PCM_RATE;
        final int stride=BLOCK*channels, perGroup=groupFrames;
        final long playableGroups=(totalFrames+perGroup-1)/perGroup;
        output.seekMap(new SeekMap(){
            @Override public boolean isSeekable(){return true;}
            @Override public long getDurationUs(){return duration;}
            @Override public SeekPoints getSeekPoints(long timeUs){
                long target=Math.min(playableGroups-1,Math.max(0,(long)(Math.min(duration,Math.max(0,timeUs))*(double)PCM_RATE/1000000/perGroup)));
                SeekPoint first=point(target);
                if(first.timeUs<timeUs&&target+1<playableGroups)return new SeekPoints(first,point(target+1));
                return new SeekPoints(first);
            }
            private SeekPoint point(long index){return new SeekPoint(index*perGroup*1000000L/PCM_RATE,HEADER+index*stride);}
        });
    }
    private void resetFilter(){cursor=0;for(int[] r:ring)Arrays.fill(r,0x69);}
    @Override public void seek(long position,long timeUs){
        if(!initialized)return;
        if(position==0){initialized=false;group=0;frames=0;return;}
        group=Math.max(0,(position-HEADER)/(BLOCK*channels));frames=group*groupFrames;resetFilter();
    }
    @Override public void release(){}
    private static long u32(byte[] b,int p){return (b[p]&255L)|((b[p+1]&255L)<<8)|((b[p+2]&255L)<<16)|((b[p+3]&255L)<<24);}
    private static long u64(byte[] b,int p){long hi=u32(b,p+4);if(hi>Integer.MAX_VALUE)throw new IllegalArgumentException("DSF length overflow");return u32(b,p)|(hi<<32);}
    private static boolean tag(byte[] b,int p,String s){for(int i=0;i<s.length();i++)if(b[p+i]!=(byte)s.charAt(i))return false;return true;}
}
