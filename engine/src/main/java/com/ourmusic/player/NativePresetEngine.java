package com.ourmusic.player;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;

final class NativePresetEngine {
    private static final boolean AVAILABLE;
    static{boolean b=false;try{System.loadLibrary("ourquickjs");b=true;}catch(LinkageError ignored){}AVAILABLE=b;}
    private static native int[] gains(int preset);
    static void show(Context c){
        if(!AVAILABLE){new AlertDialog.Builder(c).setMessage("이 CPU용 QuickJS 모듈이 없습니다.").setPositiveButton("닫기",null).show();return;}
        String[] names={"Flat","저역 강조","중역 강조","고역 완화"};
        new AlertDialog.Builder(c).setTitle("QuickJS · 로컬 EQ 프리셋")
            .setItems(names,(d,i)->{
                int[] values=gains(i);
                if(values==null||values.length!=10){new AlertDialog.Builder(c).setMessage("프리셋 계산 실패").setPositiveButton("닫기",null).show();return;}
                SharedPreferences.Editor e=c.getSharedPreferences(StudioAudioSettings.PREF,Context.MODE_PRIVATE).edit().putBoolean("studio",true);
                for(int j=0;j<values.length;j++)e.putInt("band"+j,Math.max(-12,Math.min(6,values[j])));
                e.apply();
                new AlertDialog.Builder(c).setMessage("저장 완료 · 앱을 완전히 종료한 뒤 다시 실행하면 적용됩니다.").setPositiveButton("닫기",null).show();
            }).setNegativeButton("닫기",null).show();
    }
    private NativePresetEngine(){}
}
