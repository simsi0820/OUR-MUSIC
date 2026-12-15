package com.ourmusic.player;

import android.app.Activity;
import android.content.Intent;
import android.net.VpnService;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.wireguard.android.backend.GoBackend;
import com.wireguard.android.backend.Tunnel;
import com.wireguard.config.Config;
import com.wireguard.config.Peer;
import com.wireguard.config.InetNetwork;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** Opt-in private music-server tunnel. No default internet route, DNS override or credentials on disk. */
public final class PrivateNetworkActivity extends Activity {
    private static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    private static GoBackend backend;
    private static volatile Config pending;
    private static final Tunnel TUNNEL=new Tunnel(){
        @Override public String getName(){return "OurMusicPrivate";}
        @Override public void onStateChange(State state){}
    };
    private TextView status;
    private Button pick,connect,disconnect;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(20*getResources().getDisplayMetrics().density);root.setPadding(pad,pad,pad,pad);
        status=new TextView(this);
        status.setText("WireGuard · 개인 음악 서버 전용\n사설 네트워크 주소만 보호합니다. 일반 인터넷 및 외부 음원 서비스에는 적용하지 않습니다. 설정 파일은 저장하지 않습니다.");
        root.addView(status);
        pick=button(root,"설정 파일 추가 / 교체 (.conf · ZIP)",()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),81));
        connect=button(root,"연결",()->{
            if(pending==null){show("사설 서버 설정을 먼저 가져오세요.");return;}
            Intent permission=VpnService.prepare(this);
            if(permission!=null)startActivityForResult(permission,82);else change(true);
        });
        disconnect=button(root,"연결 해제 및 설정 지우기",()->change(false));
        button(root,"닫기",()->finish());
        setContentView(root);
        WORK.execute(()->{try{show("VPN 상태: "+engine().getState(TUNNEL)+" · 개인 서버 전용");}catch(Exception|LinkageError e){show("WireGuard 초기화 실패");}});
    }
    private Button button(LinearLayout root,String title,Runnable r){Button b=new Button(this);b.setText(title);b.setOnClickListener(v->r.run());root.addView(b);return b;}
    private GoBackend engine(){if(backend==null)backend=new GoBackend(getApplicationContext());return backend;}
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(result!=RESULT_OK)return;
        if(req==82){change(true);return;}
        if(req!=81||data==null||data.getData()==null)return;
        android.net.Uri uri=data.getData();
        if(!"content".equals(uri.getScheme()))return;
        WORK.execute(()->{
            try(InputStream in=getContentResolver().openInputStream(uri)){
                if(engine().getState(TUNNEL)==Tunnel.State.UP){show("먼저 기존 연결을 해제하세요.");return;}
                if(in==null)throw new IOException();
                byte[] bytes=readProfile(in);
                try{
                    String text=new String(bytes,StandardCharsets.UTF_8);
                    StringBuilder clean=new StringBuilder();boolean iface=false;
                    for(String line:text.split("\r?\n")){
                        int comment=line.indexOf('#');if(comment>=0)line=line.substring(0,comment);
                        line=line.trim();if(line.isEmpty())continue;
                        if(line.equalsIgnoreCase("[Interface]")){
                            if(iface)throw new IOException();iface=true;clean.append("[Interface]\nIncludedApplications = ").append(getPackageName()).append('\n');continue;
                        }
                        if(line.equalsIgnoreCase("[Peer]")){clean.append("[Peer]\n");continue;}
                        int eq=line.indexOf('=');if(eq<1)throw new IOException();
                        String key=line.substring(0,eq).trim().toLowerCase(java.util.Locale.ROOT);
                        if(!java.util.Arrays.asList("privatekey","address","listenport","mtu","publickey","presharedkey","allowedips","endpoint","persistentkeepalive").contains(key))throw new IOException();
                        clean.append(line).append('\n');
                    }
                    Config config=Config.parse(new ByteArrayInputStream(clean.toString().getBytes(StandardCharsets.UTF_8)));
                    if(config.getPeers().isEmpty())throw new IOException();
                    for(Peer peer:config.getPeers()){
                        if(peer.getAllowedIps().isEmpty())throw new IOException();
                        for(InetNetwork net:peer.getAllowedIps())if(!privateRoute(net))throw new IOException();
                    }
                    pending=config;show("개인 서버 설정 추가 / 교체 완료 · 연결 버튼을 누르세요.");
                }finally{java.util.Arrays.fill(bytes,(byte)0);}
            }catch(Exception|LinkageError e){show("가져오기 실패 · 사설 주소만 사용하는 설정 파일 1개가 필요합니다. 일반 인터넷 VPN 및 DNS 변경은 지원하지 않습니다. 기존 설정은 유지됩니다.");}
        });
    }
    private static byte[] readLimited(InputStream in,int limit)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[4096];
        try{
            for(int n;(n=in.read(buf))!=-1;){
                if(n>limit-out.size())throw new IOException("Profile too large");
                out.write(buf,0,n);
            }
            return out.toByteArray();
        }finally{java.util.Arrays.fill(buf,(byte)0);}
    }
    /** Read one profile from plain text or a small ZIP. No filesystem extraction. */
    private static byte[] readProfile(InputStream in)throws IOException{
        byte[] raw=readLimited(in,262144);
        if(raw.length<4||raw[0]!=80||raw[1]!=75||raw[2]!=3||raw[3]!=4){
            if(raw.length>65536){java.util.Arrays.fill(raw,(byte)0);throw new IOException("Profile too large");}
            return raw;
        }
        byte[] chosen=null;
        try(java.util.zip.ZipInputStream zip=new java.util.zip.ZipInputStream(new ByteArrayInputStream(raw))){
            int entries=0,remaining=262144;
            for(java.util.zip.ZipEntry e;(e=zip.getNextEntry())!=null;){
                if(++entries>16)throw new IOException("Too many entries");
                byte[] data=readLimited(zip,Math.min(remaining,65536));remaining-=data.length;
                String name=e.getName();
                boolean profile=!e.isDirectory()&&!name.startsWith("__MACOSX/")&&name.toLowerCase(java.util.Locale.ROOT).endsWith(".conf");
                if(profile){
                    if(chosen!=null){java.util.Arrays.fill(data,(byte)0);throw new IOException("Multiple profiles");}
                    chosen=data;
                }else java.util.Arrays.fill(data,(byte)0);
                zip.closeEntry();
            }
            if(chosen==null)throw new IOException("No profile");
            byte[] result=chosen;chosen=null;return result;
        }finally{
            java.util.Arrays.fill(raw,(byte)0);
            if(chosen!=null)java.util.Arrays.fill(chosen,(byte)0);
        }
    }
    private static boolean privateRoute(InetNetwork net){
        byte[] a=net.getAddress().getAddress();int mask=net.getMask();
        if(a.length==4){int x=a[0]&255,y=a[1]&255;return (x==10&&mask>=8)||(x==172&&y>=16&&y<=31&&mask>=12)||(x==192&&y==168&&mask>=16);}
        return a.length==16&&(a[0]&254)==252&&mask>=7;
    }
    private void change(boolean up){
        WORK.execute(()->{
            try{
                Config config=pending;if(up&&config==null){show("설정 파일이 필요합니다.");return;}
                Tunnel.State state=engine().setState(TUNNEL,up?Tunnel.State.UP:Tunnel.State.DOWN,up?config:null);
                if(!up)pending=null;
                show("VPN 상태: "+state+" · 개인 서버 전용");
            }catch(Exception|LinkageError e){show("VPN 연결/해제 실패 · Android VPN 설정을 확인하세요.");}
        });
    }
    private void show(String message){runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())status.setText(message);});}
}
