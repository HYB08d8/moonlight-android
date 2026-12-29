package com.limelight;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class Game extends Activity implements BluetoothProfile.ServiceListener {
    private final Reports r=new Reports();
    private BluetoothAdapter adapter;
    private BluetoothHidDevice hid;
    private BluetoothDevice host;
    private boolean ready, registering, binding, active;
    private RemoteInputOverlay overlay;
    private TextView status;
    private long lastFailure;
    private final Handler main=new Handler(Looper.getMainLooper());
    private static final String CONNECT=android.Manifest.permission.BLUETOOTH_CONNECT;

    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root=new FrameLayout(this);
        root.setBackgroundColor(0xff10171f);
        setContentView(root);
        View track=new View(this);
        track.setOnTouchListener(new Track());
        root.addView(track,new FrameLayout.LayoutParams(-1,-1));
        status=new TextView(this);
        status.setTextColor(0xff9cead6);
        status.setTextSize(12);
        status.setPadding(28,14,28,14);
        status.setOnClickListener(v->devices());
        root.addView(status,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        overlay=new RemoteInputOverlay(this,root,this::key,this::release);
        adapter=getSystemService(BluetoothManager.class).getAdapter();
        if(!allowed()) requestPermissions(new String[]{CONNECT},1);
    }
    boolean allowed(){return Build.VERSION.SDK_INT<31||checkSelfPermission(CONNECT)==PackageManager.PERMISSION_GRANTED;}
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused)getWindow().getDecorView().setSystemUiVisibility(5894);
        else if(overlay!=null)release();
    }
    @Override protected void onResume(){
        super.onResume();active=true;start();
    }
    @Override protected void onPause(){
        active=false;release();super.onPause();
    }
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] result){
        super.onRequestPermissionsResult(req,p,result);
        if(active)start();
    }
    void show(String msg){ status.setText("Bluetooth  ·  "+msg); }
    void start(){
        if(adapter==null){show("지원되지 않는 기기");return;}
        if(!allowed()){show("근처 기기 권한 필요");return;}
        if(!adapter.isEnabled()){show("블루투스 켜기");return;}
        if(hid==null){
            if(!binding){
                show("HID 준비 중");
                binding=adapter.getProfileProxy(this,this,BluetoothProfile.HID_DEVICE);
                if(!binding)show("HID 기기 프로필 사용 불가");
            }
        }else if(!ready&&!registering){
            BluetoothHidDeviceAppSdpSettings info=new BluetoothHidDeviceAppSdpSettings(
                "BlueMap","Keyboard, mouse and gamepad","BlueMap",
                BluetoothHidDevice.SUBCLASS1_COMBO,Reports.descriptor());
            registering=hid.registerApp(info,null,null,getMainExecutor(),callback);
            show(registering?"등록 중":"등록 실패 · 눌러서 재시도");
        }
    }
    @Override public void onServiceConnected(int p,BluetoothProfile proxy){
        binding=false;
        if(isDestroyed()){adapter.closeProfileProxy(p,proxy);return;}
        hid=(BluetoothHidDevice)proxy;
        if(active)start();
    }
    @Override public void onServiceDisconnected(int p){
        hid=null;host=null;binding=ready=registering=false;release();show("연결 끊김 · 재시도");
    }
    @Override protected void onDestroy(){
        if(hid!=null){
            if(allowed()&&(ready||registering))hid.unregisterApp();
            adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE,hid);
            hid=null;
        }
        super.onDestroy();
    }
    void devices(){
        release();
        if(adapter==null)return;
        if(!allowed()){requestPermissions(new String[]{CONNECT},1);return;}
        if(!adapter.isEnabled()){settings();return;}
        if(!ready){start();return;}
        ArrayList<BluetoothDevice> bonded=new ArrayList<>(adapter.getBondedDevices());
        ArrayList<String> items=new ArrayList<>();
        if(host!=null)items.add("연결 해제 · "+host.getName());
        else for(BluetoothDevice d:bonded)items.add(d.getName()+"   "+d.getAddress());
        items.add("블루투스 설정에서 페어링");
        new AlertDialog.Builder(this).setTitle("BlueMap · 태블릿 선택")
          .setItems(items.toArray(new String[0]),(d,i)->{
              if(i==items.size()-1){settings();return;}
              if(!ready||hid==null)return;
              if(host!=null){hid.disconnect(host);return;}
              if(i<bonded.size())show(hid.connect(bonded.get(i))?"연결 중":"연결 실패");
          }).setNegativeButton("닫기",null).show();
    }
    void settings(){startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS));}
    private final BluetoothHidDevice.Callback callback=new BluetoothHidDevice.Callback(){
        @Override public void onAppStatusChanged(BluetoothDevice plugged,boolean registered){
            if(hid==null)return;
            registering=false; ready=registered;
            if(!ready){host=null;release();show("등록 해제 · 재시도");return;}
            List<BluetoothDevice> connected=hid.getConnectedDevices();
            if(!connected.isEmpty()) connected(connected.get(0));
            else show("태블릿 선택");
        }
        @Override public void onConnectionStateChanged(BluetoothDevice device,int state){
            if(hid==null)return;
            if(state==BluetoothProfile.STATE_CONNECTED)connected(device);
            else if(state==BluetoothProfile.STATE_DISCONNECTED&&(host==null||device.equals(host))){
                host=null;release();show("태블릿 선택");
            }
        }
        @Override public void onGetReport(BluetoothDevice d,byte type,byte id,int size){
            if(hid==null)return;
            byte[] data=null;
            if(type==BluetoothHidDevice.REPORT_TYPE_INPUT)
                data=id==1?r.keyboard():id==2?r.pointer(0,0,0,0):id==3?r.pad:null;
            if(type==BluetoothHidDevice.REPORT_TYPE_OUTPUT&&id==1)data=new byte[1];
            if(data==null)hid.reportError(d,BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID);
            else hid.replyReport(d,type,id,data);
        }
    };
    void connected(BluetoothDevice d){
        host=d;release();show(d.getName()+" · 연결됨");
    }
    boolean send(int id,byte[] data){
        if(host==null||hid==null||!allowed())return false;
        if(hid.sendReport(host,id,data))return true;
        if(SystemClock.elapsedRealtime()-lastFailure>2000){
            show("전송 실패 · 연결 확인");lastFailure=SystemClock.elapsedRealtime();
        }
        return false;
    }
    void release(){
        overlay.releaseAll();r.reset();
        send(1,r.keyboard());send(2,r.pointer(0,0,0,0));send(3,r.pad);
    }
    void key(int k,boolean down){
        if(k<=-101&&k>=-117){
            r.button(-101-k,down);send(3,r.pad);
        }else if(k<=-11&&k>=-15){
            int mask=new int[]{1,4,2,8,16}[-11-k];
            r.mouse=down?r.mouse|mask:r.mouse&~mask;
            send(2,r.pointer(0,0,0,0));
        }else{
            int u=Keys.usage(k);
            if(u==0)return;
            if(down)r.keys.add(u);else r.keys.remove(u);
            send(1,r.keyboard());
        }
    }
    void sendOverlayAxes(short lx,short ly,short rx,short ry){
        r.axes(lx,ly,rx,ry);send(3,r.pad);
    }
    void sendOverlayMotion(int x,int y,int wheel,int pan){
        r.wheel+=wheel;r.pan+=pan;
        int w=r.wheel/120,p=r.pan/120;
        r.wheel%=120;r.pan%=120;
        while(x!=0||y!=0||w!=0||p!=0){
            byte[] data=r.pointer(x,y,w,p);
            if(!send(2,data))break;
            x-=data[1];y-=data[2];w-=data[3];p-=data[4];
        }
    }
    boolean sendOverlayText(String s){
        if(host==null||!r.keys.isEmpty())return false;
        String plain="abcdefghijklmnopqrstuvwxyz1234567890\n\u001b\b\t -=[]\\#;'`,./";
        String shifted="ABCDEFGHIJKLMNOPQRSTUVWXYZ!@#$%^&*()     _+{}|~:\"~<>?";
        for(char c:s.toCharArray())if(plain.indexOf(c)<0&&shifted.indexOf(c)<0)return false;
        for(char c:s.toCharArray()){
            int i=plain.indexOf(c);
            boolean shift=i<0||c=='#';
            if(shift)i=shifted.indexOf(c);
            if(c=='~')i=49;
            boolean ok=send(1,new byte[]{(byte)(shift?2:0),0,(byte)(i+4),0,0,0,0,0});
            if(!send(1,new byte[8])||!ok)return false;
        }
        return true;
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        if(overlay!=null){overlay.observeGlideTouch(e);if(overlay.handleEditTouch(e))return true;}
        return super.dispatchTouchEvent(e);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        int k=e.getKeyCode();
        if((k==24||k==25)&&getSharedPreferences("RemoteInput",0).getBoolean("volumeMouse",true)){
            int mask=k==24?1:2;
            r.volume=e.getAction()==0?r.volume|mask:r.volume&~mask;
            send(2,r.pointer(0,0,0,0));return true;
        }
        return super.dispatchKeyEvent(e);
    }
    private final class Track implements View.OnTouchListener {
        float x,y;boolean tap;
        @Override public boolean onTouch(View v,MotionEvent e){
            int a=e.getActionMasked();
            if(a==0){x=e.getX();y=e.getY();tap=true;}
            else if(a==MotionEvent.ACTION_MOVE){
                int dx=(int)(e.getX()-x),dy=(int)(e.getY()-y);
                if(tap&&Math.hypot(dx,dy)<ViewConfiguration.get(Game.this).getScaledTouchSlop())return true;
                tap=false;sendOverlayMotion(dx,dy,0,0);x+=dx;y+=dy;
            }else if(a==1&&tap&&e.getEventTime()-e.getDownTime()<300&&(r.mouse&1)==0){
                key(-11,true);key(-11,false);
            }else tap=false;
            return true;
        }
    }
}