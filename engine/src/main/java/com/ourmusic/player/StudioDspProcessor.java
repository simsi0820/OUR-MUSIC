package com.ourmusic.player;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.media3.common.C;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

@UnstableApi
final class StudioDspProcessor extends BaseAudioProcessor {
    private final SharedPreferences prefs;
    private StudioDsp dsp;
    private String signature="";
    private int rate,channels;
    private double[] frame;
    private volatile ReplayGainEngine.Gains replayGain = new ReplayGainEngine.Gains(Double.NaN,Double.NaN);
    private double smoothedGain=1;
    void setReplayGain(ReplayGainEngine.Gains gains){replayGain=gains;}

    StudioDspProcessor(Context context){
        prefs=context.getSharedPreferences(StudioAudioSettings.PREF,Context.MODE_PRIVATE);
    }
    @Override protected AudioFormat onConfigure(AudioFormat format) throws UnhandledAudioFormatException {
        if(format.encoding!=C.ENCODING_PCM_16BIT||format.channelCount<1||format.channelCount>2)
            return AudioFormat.NOT_SET;
        return format;
    }
    @Override protected void onFlush(){
        rate=inputAudioFormat.sampleRate;channels=inputAudioFormat.channelCount;
        frame=null;smoothedGain=1;
        if(channels>=1&&channels<=2&&rate>0){
            frame=new double[channels];signature="";dsp=null;
        }
    }
    @Override protected void onReset(){dsp=null;frame=null;signature="";}
    @Override public void queueInput(ByteBuffer input){
        ByteBuffer out=replaceOutputBuffer(input.remaining()).order(ByteOrder.LITTLE_ENDIAN);
        input.order(ByteOrder.LITTLE_ENDIAN);
        if(frame==null){out.put(input);out.flip();return;}
        int[] gains=new int[StudioDsp.BANDS.length];
        int[] frequencies=new int[gains.length];double[] qs=new double[gains.length];
        StringBuilder key=new StringBuilder();
        for(int i=0;i<gains.length;i++){
            gains[i]=prefs.getInt("band"+i,0);
            frequencies[i]=prefs.getInt("freq"+i,StudioDsp.BANDS[i]);qs[i]=prefs.getInt("q"+i,140)/100.0;
            key.append(gains[i]).append('/').append(frequencies[i]).append('/').append(qs[i]).append(',');
        }
        int preamp=prefs.getInt("preamp",0),balance=prefs.getInt("balance",0),cross=prefs.getInt("crossfeed",0);
        boolean mono=prefs.getBoolean("mono",false),limit=prefs.getBoolean("limiter",true);
        key.append(preamp).append(',').append(balance).append(',').append(cross).append(',').append(mono).append(',').append(limit);
        int width=prefs.getInt("width",100);key.append(',').append(width);
        String next=key.toString();
        if(dsp==null||!signature.equals(next)){
            dsp=new StudioDsp(rate,channels,gains,preamp,balance,mono,cross,limit,frequencies,qs,width);signature=next;
        }
        double db=prefs.getBoolean("replaygain",false)?replayGain.selected(prefs.getBoolean("replaygain_album",false)):0;
        double targetGain=Math.pow(10,db/20.0), step=1-Math.exp(-1.0/(0.05*rate));
        while(input.remaining()>=channels*2){
            smoothedGain+=step*(targetGain-smoothedGain);
            for(int c=0;c<channels;c++)frame[c]=input.getShort()/32768.0*smoothedGain;
            dsp.process(frame);
            for(int c=0;c<channels;c++)out.putShort((short)Math.max(-32768,Math.min(32767,Math.round(frame[c]*32768))));
        }
        // The audio sink delivers complete frames. Preserve unexpected trailing bytes rather than spinning.
        if(input.hasRemaining())out.put(input);
        out.flip();
    }
}
