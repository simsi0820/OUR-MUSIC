package com.ourmusic.player;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Ten configurable peaking filters; gain is shared with the graphic EQ. */
final class ParametricEqSettings {
    static void show(Context c){
        SharedPreferences p=c.getSharedPreferences(StudioAudioSettings.PREF,Context.MODE_PRIVATE);
        LinearLayout root=new LinearLayout(c);root.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(16*c.getResources().getDisplayMetrics().density);root.setPadding(pad,pad,pad,pad);
        TextView note=new TextView(c);note.setText("Studio DSP 모드에서 적용. 주파수 20~20,000 Hz / Q 0.20~12.00 / 게인 -12~+6 dB. 과도한 부스트를 피하도록 자동 감쇠합니다.");
        root.addView(note);
        EditText[][] e=new EditText[10][3];
        for(int i=0;i<10;i++){
            TextView t=new TextView(c);t.setText("필터 "+(i+1)+" · Hz / Q / dB");root.addView(t);
            LinearLayout row=new LinearLayout(c);
            String[] values={Integer.toString(p.getInt("freq"+i,StudioDsp.BANDS[i])),Double.toString(p.getInt("q"+i,140)/100.0),Integer.toString(p.getInt("band"+i,0))};
            for(int j=0;j<3;j++){EditText x=new EditText(c);x.setSingleLine(true);x.setInputType(8194|4096);x.setText(values[j]);e[i][j]=x;row.addView(x,new LinearLayout.LayoutParams(0,-2,1));}
            root.addView(row);
        }
        ScrollView scroll=new ScrollView(c);scroll.addView(root);
        AlertDialog dialog=new AlertDialog.Builder(c).setTitle("10밴드 Parametric EQ").setView(scroll).setPositiveButton("저장",null).setNeutralButton("초기화",(d,w)->{
            SharedPreferences.Editor ed=p.edit();for(int i=0;i<10;i++)ed.remove("freq"+i).remove("q"+i).remove("band"+i);ed.apply();
        }).setNegativeButton("취소",null).create();
        dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{
            try{
                SharedPreferences.Editor ed=p.edit();
                for(int i=0;i<10;i++){
                    int hz=Integer.parseInt(e[i][0].getText().toString());double q=Double.parseDouble(e[i][1].getText().toString());int gain=Integer.parseInt(e[i][2].getText().toString());
                    if(hz<20||hz>20000||!Double.isFinite(q)||q<.2||q>12||gain< -12||gain>6)throw new IllegalArgumentException();
                    ed.putInt("freq"+i,hz).putInt("q"+i,(int)Math.round(q*100)).putInt("band"+i,gain);
                }
                ed.apply();dialog.dismiss();
            }catch(RuntimeException ex){Toast.makeText(c,"입력 범위를 확인하세요.",Toast.LENGTH_SHORT).show();}
        }));dialog.show();
    }
    private ParametricEqSettings(){}
}
