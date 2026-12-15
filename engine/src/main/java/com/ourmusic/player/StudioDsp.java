package com.ourmusic.player;

/** Standalone stereo/mono DSP; all gain controls preserve digital headroom. */
final class StudioDsp {
    static final int[] BANDS={31,63,125,250,500,1000,2000,4000,8000,16000};
    private final int channels, rate;
    private final Biquad[][] eq;
    private final double crossCoefficient,release;
    private double lowL,lowR,limiterGain=1.0;
    private final double preamp, left, right, mix, cross, threshold;
    private final boolean mono, limiter;
    private final double width;

    StudioDsp(int rate,int channels,int[] gains,int preampDb,int balance,
              boolean mono,int crossfeed,boolean limiter) {
        this(rate,channels,gains,preampDb,balance,mono,crossfeed,limiter,BANDS,new double[]{1.4,1.4,1.4,1.4,1.4,1.4,1.4,1.4,1.4,1.4},100);
    }
    StudioDsp(int rate,int channels,int[] gains,int preampDb,int balance,
              boolean mono,int crossfeed,boolean limiter,int[] frequencies,double[] qs,int widthPercent) {
        this.rate=rate;this.channels=channels;this.mono=mono;this.limiter=limiter;
        width=Math.max(0,Math.min(100,widthPercent))/100.0;
        cross=Math.max(0,Math.min(30,crossfeed))/100.0;mix=1-cross;
        crossCoefficient=1-Math.exp(-2*Math.PI*700/rate);
        release=1-Math.exp(-1.0/(0.08*rate));
        int boost=0;
        eq=new Biquad[channels][BANDS.length];
        for(int i=0;i<BANDS.length;i++){
            int db=Math.max(-12,Math.min(6,gains[i]));
            int hz=Math.max(20,Math.min(20000,frequencies[i]));
            double q=Math.max(0.2,Math.min(12,qs[i]));
            if(hz>=rate*0.45)db=0;
            if(db>0)boost+=db;
            for(int c=0;c<channels;c++)eq[c][i]=new Biquad(rate,hz,db,q);
        }
        preamp=Math.pow(10,Math.max(-78,Math.min(0,preampDb)-boost)/20.0);
        double b=Math.max(-100,Math.min(100,balance))/100.0;
        left=b>0?1-b:1;right=b<0?1+b:1;
        threshold=Math.pow(10,-1.0/20.0);
    }

    void process(double[] frame){
        for(int c=0;c<channels;c++){
            double x=frame[c]*preamp;
            for(Biquad f:eq[c])x=f.apply(x);
            frame[c]=x;
        }
        if(channels==2){
            double l=frame[0],r=frame[1];
            lowL+=crossCoefficient*(l-lowL);
            lowR+=crossCoefficient*(r-lowR);
            if(mono){l=r=(l+r)*0.5;}
            else if(cross>0){l=mix*l+cross*lowR;r=mix*r+cross*lowL;}
            double mid=(l+r)*0.5,side=(l-r)*0.5*width;
            frame[0]=(mid+side)*left;frame[1]=(mid-side)*right;
        }
        if(limiter){
            double peak=0;
            for(int c=0;c<channels;c++)peak=Math.max(peak,Math.abs(frame[c]));
            double target=peak>threshold?threshold/peak:1;
            if(target<limiterGain)limiterGain=target;
            else limiterGain+=release*(target-limiterGain);
        }
        for(int c=0;c<channels;c++){
            double x=frame[c]*(limiter?limiterGain:1);
            frame[c]=Double.isFinite(x)?Math.max(-1,Math.min(1,x)):0;
        }
    }

    private static final class Biquad {
        final double b0,b1,b2,a1,a2;
        final boolean bypass;
        double z1,z2;
        Biquad(int rate,int hz,int db,double q){
            bypass=db==0||hz>=rate*0.45;
            if(bypass){b0=1;b1=b2=a1=a2=0;return;}
            double a=Math.pow(10,db/40.0),w=2*Math.PI*hz/rate;
            double alpha=Math.sin(w)/(2*q),cos=Math.cos(w);
            double a0=1+alpha/a;
            b0=(1+alpha*a)/a0;b1=-2*cos/a0;b2=(1-alpha*a)/a0;
            a1=-2*cos/a0;a2=(1-alpha/a)/a0;
        }
        double apply(double x){
            if(bypass)return x;
            double y=b0*x+z1;
            z1=b1*x-a1*y+z2;z2=b2*x-a2*y;
            return y;
        }
    }
}
