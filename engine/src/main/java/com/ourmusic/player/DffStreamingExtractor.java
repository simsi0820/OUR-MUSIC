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
import androidx.media3.extractor.TrackOutput;
import java.io.IOException;
import java.util.Arrays;

/** Local uncompressed DSDIFF, MSB-first interleaved DSD to 24-bit PCM.
 * DST is explicitly unsupported. Not DoP or bit-perfect DSD output.
 */
@UnstableApi
final class DffStreamingExtractor implements Extractor {
    private static final int RATE=88200, BLOCK=1024;
    private TrackOutput track;
    private ExtractorOutput output;
    private int channels, rate, stride, history, cursor;
    private long frames, totalFrames, dataStart;
    private boolean initialized;
    private float[][] lut;
    private int[][] ring;
    private byte[] raw, pcm;

    @Override public boolean sniff(ExtractorInput in)throws IOException{
        byte[] h=new byte[16];
        try{return in.peekFully(h,0,16,true)&&tag(h,0,"FRM8")&&tag(h,12,"DSD ");}
        catch(java.io.EOFException e){return false;}
        finally{in.resetPeekPosition();}
    }
    @Override public void init(ExtractorOutput out){output=out;track=out.track(0,C.TRACK_TYPE_AUDIO);}
    @Override public int read(ExtractorInput in,PositionHolder seek)throws IOException{
        if(!initialized){parse(in);return RESULT_CONTINUE;}
        if(frames>=totalFrames)return RESULT_END_OF_INPUT;
        int count=(int)Math.min(BLOCK,totalFrames-frames), size=count*stride*channels;
        in.readFully(raw,0,size);
        int p=0;
        for(int f=0;f<count;f++){
            for(int b=0;b<stride;b++){
                for(int c=0;c<channels;c++)ring[c][cursor]=raw[(f*stride+b)*channels+c]&255;
                cursor=(cursor+1)%history;
            }
            for(int c=0;c<channels;c++){
                double v=0;int at=cursor;
                for(int k=0;k<history;k++){
                    v+=lut[k][ring[c][at]];
                    if(++at==history)at=0;
                }
                int x=(int)Math.round(Math.max(-1,Math.min(1,v*.8))*8388607);
                pcm[p++]=(byte)x;pcm[p++]=(byte)(x>>8);pcm[p++]=(byte)(x>>16);
            }
        }
        track.sampleData(new ParsableByteArray(pcm,p),p);
        track.sampleMetadata(frames*1000000L/RATE,C.BUFFER_FLAG_KEY_FRAME,p,0,null);
        frames+=count;return RESULT_CONTINUE;
    }
    private void parse(ExtractorInput in)throws IOException{
        if(in.getPosition()!=0)throw new IOException("Missing DFF header");
        byte[] h=new byte[16];in.readFully(h,0,16);
        if(!tag(h,0,"FRM8")||!tag(h,12,"DSD "))throw new IOException("Invalid DFF");
        long form=size(h,4);
        if(form<4||form>Long.MAX_VALUE-12)throw new IOException("DFF form size");
        long end=form+12, length=in.getLength();
        if(length!=C.LENGTH_UNSET&&end>length)throw new IOException("Truncated DFF");
        rate=0;channels=0;boolean uncompressed=false,props=false;
        byte[] chunk=new byte[12];
        while(in.getPosition()<=end-12){
            in.readFully(chunk,0,12);long n=size(chunk,4);
            long start=in.getPosition();long next=boundary(start,n,end);
            if(tag(chunk,0,"PROP")){
                if(props||n<4||n>4*1024*1024)throw new IOException("DFF property size");
                props=true;byte[] type=new byte[4];in.readFully(type,0,4);
                if(!tag(type,0,"SND "))throw new IOException("DFF property type");
                long propEnd=start+n;
                while(in.getPosition()<=propEnd-12){
                    in.readFully(chunk,0,12);long m=size(chunk,4), sub=in.getPosition();
                    long subNext=boundary(sub,m,propEnd);
                    if(tag(chunk,0,"FS ")){
                        if(m!=4||rate!=0)throw new IOException("DFF sample rate");
                        byte[] v=new byte[4];in.readFully(v,0,4);
                        long r=u32(v,0);if(r>Integer.MAX_VALUE)throw new IOException("DFF rate");rate=(int)r;
                    }else if(tag(chunk,0,"CHNL")){
                        if(m<2||channels!=0)throw new IOException("DFF channels");
                        byte[] v=new byte[2];in.readFully(v,0,2);
                        channels=((v[0]&255)<<8)|(v[1]&255);
                        if(m!=2+4L*channels)throw new IOException("DFF channel table");
                    }else if(tag(chunk,0,"CMPR")){
                        if(m<5)throw new IOException("DFF compression");
                        byte[] v=new byte[4];in.readFully(v,0,4);
                        uncompressed=tag(v,0,"DSD ");
                    }
                    skip(in,subNext-in.getPosition());
                }
                if(in.getPosition()!=propEnd)throw new IOException("Incomplete DFF property");
            }else if(tag(chunk,0,"DST ")){
                throw new IOException("DST compressed DFF is not supported");
            }else if(tag(chunk,0,"DSD ")){
                if(!props||!uncompressed||(channels!=1&&channels!=2)||
                    (rate!=2822400&&rate!=5644800&&rate!=11289600))throw new IOException("Unsupported DFF format");
                stride=rate/RATE/8;
                if(n%channels!=0)throw new IOException("DFF channel alignment");
                totalFrames=n/(stride*channels);
                if(totalFrames<1||totalFrames>Long.MAX_VALUE/1000000L)throw new IOException("DFF duration");
                dataStart=start;setup();initialized=true;frames=0;
                track.format(new Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setSampleRate(RATE)
                    .setChannelCount(channels).setPcmEncoding(C.ENCODING_PCM_24BIT).build());
                output.endTracks();
                output.seekMap(new SeekMap.Unseekable(totalFrames*1000000L/RATE));
                return;
            }
            // Bound metadata traversal; never scan arbitrary multi-gigabyte unknown chunks.
            if(next>64L*1024*1024)throw new IOException("DFF metadata too large");
            skip(in,next-in.getPosition());
        }
        throw new IOException("DFF sound data missing");
    }
    private void setup(){
        history=stride*16;int taps=history*8;double[] coeff=new double[taps];double sum=0,fc=35000.0/rate;
        for(int i=0;i<taps;i++){
            double x=i-(taps-1)/2.0;
            double sinc=x==0?2*fc:Math.sin(2*Math.PI*fc*x)/(Math.PI*x);
            coeff[i]=sinc*(.42-.5*Math.cos(2*Math.PI*i/(taps-1))+.08*Math.cos(4*Math.PI*i/(taps-1)));
            sum+=coeff[i];
        }
        lut=new float[history][256];
        for(int k=0;k<history;k++)for(int v=0;v<256;v++){
            double y=0;for(int b=0;b<8;b++)y+=(((v>>(7-b))&1)==1?1:-1)*coeff[k*8+b]/sum;
            lut[k][v]=(float)y;
        }
        ring=new int[channels][history];
        for(int[] r:ring)Arrays.fill(r,0x69);
        cursor=0;raw=new byte[BLOCK*stride*channels];pcm=new byte[BLOCK*channels*3];
    }
    @Override public void seek(long position,long timeUs){
        if(position==0){initialized=false;frames=0;}
        else if(initialized&&position==dataStart){frames=0;cursor=0;for(int[] r:ring)Arrays.fill(r,0x69);}
    }
    @Override public void release(){}
    private static void skip(ExtractorInput in,long n)throws IOException{
        if(n<0||n>64L*1024*1024)throw new IOException("DFF metadata size");
        in.skipFully((int)n);
    }
    private static long boundary(long start,long n,long end)throws IOException{
        long pad=n&1;
        if(start>end||n>end-start||pad>end-start-n)throw new IOException("DFF chunk bounds");
        return start+n+pad;
    }
    private static long size(byte[] b,int p)throws IOException{
        long hi=u32(b,p);
        if(hi>Integer.MAX_VALUE)throw new IOException("DFF chunk overflow");
        return (hi<<32)|u32(b,p+4);
    }
    private static long u32(byte[] b,int p){return ((b[p]&255L)<<24)|((b[p+1]&255L)<<16)|((b[p+2]&255L)<<8)|(b[p+3]&255L);}
    private static boolean tag(byte[] b,int p,String s){for(int i=0;i<s.length();i++)if(b[p+i]!=(byte)s.charAt(i))return false;return true;}
}
