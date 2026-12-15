package com.ourmusic.player;

import androidx.media3.common.C;
import androidx.media3.common.Metadata;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.extractor.metadata.id3.TextInformationFrame;
import androidx.media3.extractor.metadata.vorbis.VorbisComment;
import java.util.Locale;

/** Tag-based attenuation only. Never guesses gain from bitrate or raises volume. */
@UnstableApi
final class ReplayGainEngine {
    static final class Gains {
        final double track, album;
        Gains(double track,double album){this.track=track;this.album=album;}
        double selected(boolean albumMode){
            double d=albumMode&&Double.isFinite(album)?album:track;
            return Double.isFinite(d)?Math.max(-30,Math.min(0,d)):0;
        }
    }

    static Gains fromTracks(Tracks tracks){
        double track=Double.NaN,album=Double.NaN;
        for(Tracks.Group group:tracks.getGroups()){
            if(group.getType()!=C.TRACK_TYPE_AUDIO)continue;
            for(int i=0;i<group.length;i++){
                if(!group.isTrackSelected(i))continue;
                Metadata m=group.getTrackFormat(i).metadata;
                if(m==null)continue;
                for(int j=0;j<m.length();j++){
                    Metadata.Entry e=m.get(j);String key=null,value=null;
                    if(e instanceof VorbisComment){
                        VorbisComment v=(VorbisComment)e;key=v.key;value=v.value;
                    }else if(e instanceof TextInformationFrame){
                        TextInformationFrame f=(TextInformationFrame)e;
                        if("TXXX".equals(f.id)&&!f.values.isEmpty()){key=f.description;value=f.values.get(0);}
                    }
                    if(key==null||value==null)continue;
                    key=key.trim().toUpperCase(Locale.ROOT);
                    double gain=parse(value);
                    if(!Double.isFinite(gain))continue;
                    if("REPLAYGAIN_TRACK_GAIN".equals(key))track=gain;
                    if("REPLAYGAIN_ALBUM_GAIN".equals(key))album=gain;
                }
            }
        }
        return new Gains(track,album);
    }

    private static double parse(String value){
        try{
            String s=value.trim().toLowerCase(Locale.ROOT).replace("db","").trim();
            double n=Double.parseDouble(s);
            return Double.isFinite(n)&&Math.abs(n)<=60?n:Double.NaN;
        }catch(RuntimeException e){return Double.NaN;}
    }
    private ReplayGainEngine(){}
}
