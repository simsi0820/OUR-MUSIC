package com.ourmusic.wear;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.google.android.gms.wearable.MessageClient;
import com.google.android.gms.wearable.MessageEvent;
import com.google.android.gms.wearable.Node;
import com.google.android.gms.wearable.Wearable;
import java.nio.charset.StandardCharsets;

public final class WatchActivity extends Activity implements MessageClient.OnMessageReceivedListener {
    private TextView status;
    private volatile String selectedNode;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(20*getResources().getDisplayMetrics().density);root.setPadding(pad,pad,pad,pad);
        status=new TextView(this);status.setText("OUR MUSIC · 휴대폰 리모컨");status.setGravity(17);root.addView(status);
        button(root,"재생","play");button(root,"일시정지","pause");button(root,"이전 곡","prev");button(root,"다음 곡","next");button(root,"상태 새로고침","state");
        scroll.addView(root);setContentView(scroll);
    }
    private void button(LinearLayout root,String label,String command){Button b=new Button(this);b.setText(label);b.setOnClickListener(v->send(command));root.addView(b);}
    private void send(String command){
        status.setText("휴대폰 연결 확인 중");
        Wearable.getNodeClient(this).getConnectedNodes().addOnSuccessListener(nodes->{
            Node near=null;int n=0;
            for(Node node:nodes)if(node.isNearby()){near=node;n++;}
            if(n!=1){status.setText("가까운 연결 휴대폰 1대가 필요합니다.");return;}
            selectedNode=near.getId();
            Wearable.getMessageClient(this).sendMessage(selectedNode,"/ourmusic/command",command.getBytes(StandardCharsets.UTF_8))
                .addOnSuccessListener(id->status.setText("명령 전송 · 응답 대기"))
                .addOnFailureListener(e->status.setText("전송 실패"));
        }).addOnFailureListener(e->status.setText("연결 실패"));
    }
    @Override protected void onStart(){super.onStart();Wearable.getMessageClient(this).addListener(this);}
    @Override protected void onStop(){Wearable.getMessageClient(this).removeListener(this);super.onStop();}
    @Override public void onMessageReceived(MessageEvent e){
        if(!"/ourmusic/state".equals(e.getPath())||selectedNode==null||!selectedNode.equals(e.getSourceNodeId())||e.getData().length>2048)return;
        String msg=new String(e.getData(),StandardCharsets.UTF_8);runOnUiThread(()->status.setText(msg));
    }
}
