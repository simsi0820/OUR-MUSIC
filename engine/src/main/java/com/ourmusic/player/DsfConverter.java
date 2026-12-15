package com.ourmusic.player;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

/** Local, offline DSF to 24-bit PCM WAV conversion. No third-party decoder binary. */
final class DsfConverter {
    interface Progress { void update(int percent) throws IOException; }

    private static void readFully(InputStream in, byte[] b) throws IOException {
        int off=0;
        while (off<b.length) {
            int n=in.read(b,off,b.length-off);
            if(n<0) throw new EOFException("DSF 파일이 잘렸습니다.");
            if(n==0) continue;
            off+=n;
        }
    }
    private static long u32(byte[] b,int p) {
        return (b[p]&255L)|((b[p+1]&255L)<<8)|((b[p+2]&255L)<<16)|((b[p+3]&255L)<<24);
    }
    private static long u64(byte[] b,int p) throws IOException {
        long high=u32(b,p+4);
        if(high>Integer.MAX_VALUE) throw new IOException("지원 범위를 초과한 DSF 크기입니다.");
        return u32(b,p)|(high<<32);
    }
    private static boolean tag(byte[] b,int p,String s) {
        for(int i=0;i<s.length();i++) if(b[p+i]!=(byte)s.charAt(i)) return false;
        return true;
    }
    private static void ascii(OutputStream o,String s) throws IOException {
        for(int i=0;i<s.length();i++) o.write(s.charAt(i));
    }
    private static void le(OutputStream o,long value,int count) throws IOException {
        for(int i=0;i<count;i++) o.write((int)(value>>(8*i))&255);
    }

    static void convert(InputStream raw,OutputStream destination,Progress progress) throws IOException {
        BufferedInputStream in=new BufferedInputStream(raw,65536);
        BufferedOutputStream out=new BufferedOutputStream(destination,65536);
        byte[] head=new byte[28],fmt=new byte[52],data=new byte[12];
        readFully(in,head);
        if(!tag(head,0,"DSD ")||u64(head,4)!=28) throw new IOException("DSF 헤더가 아닙니다.");
        readFully(in,fmt);
        if(!tag(fmt,0,"fmt ")||u64(fmt,4)!=52||u32(fmt,12)!=1||u32(fmt,16)!=0)
            throw new IOException("지원하지 않는 DSF 형식입니다.");
        int channels=(int)u32(fmt,24),rate=(int)u32(fmt,28),order=(int)u32(fmt,32);
        long samples=u64(fmt,36);
        int block=(int)u32(fmt,44);
        if(channels<1||channels>2||block!=4096||(order!=1&&order!=8)||
           (rate!=2822400&&rate!=5644800&&rate!=11289600)||samples<=0)
            throw new IOException("모노/스테레오 DSD64·128·256 DSF만 지원합니다.");
        readFully(in,data);
        if(!tag(data,0,"data")) throw new IOException("DSF 데이터가 없습니다.");
        long payload=u64(data,4)-12;
        long channelBytes=samples/8+(samples%8==0?0:1);
        long groups=channelBytes/block+(channelBytes%block==0?0:1);
        if(groups>Long.MAX_VALUE/(block*channels)||payload<groups*block*channels)
            throw new IOException("DSF 데이터 길이가 잘못되었습니다.");
        final int pcmRate=88200,ratio=rate/pcmRate,bytesPerFrame=ratio/8;
        long frames=samples/ratio;
        if(frames<=0||frames>(0xffffffffL-37)/(3*channels))
            throw new IOException("WAV의 4GB 한도를 초과합니다.");
        long wavBytes=frames*channels*3;
        ascii(out,"RIFF");le(out,36+wavBytes+(wavBytes&1),4);ascii(out,"WAVEfmt ");
        le(out,16,4);le(out,1,2);le(out,channels,2);le(out,pcmRate,4);
        le(out,pcmRate*channels*3L,4);le(out,channels*3,2);le(out,24,2);
        ascii(out,"data");le(out,wavBytes,4);

        // Blackman-windowed sinc low-pass before decimation. Byte lookup tables
        // avoid recomputing one-bit convolution coefficients for every output sample.
        int taps=ratio*16, history=taps/8;
        double[] h=new double[taps];
        double fc=35000.0/rate, sum=0;
        for(int i=0;i<taps;i++){
            double x=i-(taps-1)/2.0;
            double sinc=x==0?2*fc:Math.sin(2*Math.PI*fc*x)/(Math.PI*x);
            double window=0.42-0.5*Math.cos(2*Math.PI*i/(taps-1))
                            +0.08*Math.cos(4*Math.PI*i/(taps-1));
            h[i]=sinc*window;sum+=h[i];
        }
        float[][] lut=new float[history][256];
        for(int group=0;group<history;group++){
            for(int value=0;value<256;value++){
                double v=0;
                for(int bit=0;bit<8;bit++){
                    int shift=order==1?bit:7-bit;
                    v+=(((value>>shift)&1)==1?1:-1)*h[group*8+bit]/sum;
                }
                lut[group][value]=(float)v;
            }
        }

        byte[][] bytes=new byte[channels][block];
        int[][] ring=new int[channels][history];
        for(int[] row:ring) Arrays.fill(row,0x69);
        int cursor=0,phase=0,lastPercent=-1;
        long remainingBytes=channelBytes,written=0;
        for(long g=0;g<groups&&written<frames;g++){
            for(int ch=0;ch<channels;ch++) readFully(in,bytes[ch]);
            int valid=(int)Math.min(block,remainingBytes);
            remainingBytes-=valid;
            for(int j=0;j<valid&&written<frames;j++){
                for(int ch=0;ch<channels;ch++) ring[ch][cursor]=bytes[ch][j]&255;
                cursor=(cursor+1)%history;
                if(++phase<bytesPerFrame) continue;
                phase=0;
                for(int ch=0;ch<channels;ch++){
                    double v=0;int pos=cursor;
                    for(int k=0;k<history;k++){
                        v+=lut[k][ring[ch][pos]];
                        if(++pos==history) pos=0;
                    }
                    // Fixed headroom; no automatic normalization.
                    int pcm=(int)Math.round(Math.max(-1,Math.min(1,v*0.8))*8388607);
                    le(out,pcm,3);
                }
                written++;
            }
            int percent=(int)(written*100.0/frames);
            if(percent!=lastPercent){progress.update(percent);lastPercent=percent;}
        }
        if(written!=frames) throw new IOException("DSF 변환 결과가 불완전합니다.");
        if((wavBytes&1)!=0) out.write(0);
        out.flush();
    }
    private DsfConverter() {}
}
