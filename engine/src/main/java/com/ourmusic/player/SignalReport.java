package com.ourmusic.player;

/** Sample-domain statistics. Not LUFS, true peak, or calibrated SPL. */
final class SignalReport {
    final double peak, rms, correlation;
    final int frames, clipped;
    final float[] envelope;
    private SignalReport(double peak,double rms,double correlation,int frames,int clipped,float[] envelope){
        this.peak=peak;this.rms=rms;this.correlation=correlation;this.frames=frames;this.clipped=clipped;this.envelope=envelope;
    }
    static SignalReport analyze(float[][] pcm,int bins){
        if(pcm==null||pcm.length!=2||pcm[0]==null||pcm[1]==null||pcm[0].length==0||pcm[0].length!=pcm[1].length||bins<1||bins>2048)
            throw new IllegalArgumentException("Invalid stereo PCM");
        int n=pcm[0].length, count=0;double peak=0,sumL=0,sumR=0,cross=0;
        float[] env=new float[bins];
        for(int i=0;i<n;i++){
            double l=Float.isFinite(pcm[0][i])?pcm[0][i]:0;
            double r=Float.isFinite(pcm[1][i])?pcm[1][i]:0;
            double p=Math.max(Math.abs(l),Math.abs(r));peak=Math.max(peak,p);
            if(p>=1.0)count++;
            sumL+=l*l;sumR+=r*r;cross+=l*r;
            int bin=(int)((long)i*bins/n);env[bin]=Math.max(env[bin],(float)p);
        }
        double denom=Math.sqrt(sumL*sumR);
        return new SignalReport(peak,Math.sqrt((sumL+sumR)/(2.0*n)),denom>0?Math.max(-1,Math.min(1,cross/denom)):Double.NaN,n,count,env);
    }
    static double db(double amplitude){return amplitude>0?20*Math.log10(amplitude):Double.NEGATIVE_INFINITY;}
}
