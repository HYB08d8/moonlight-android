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

public final class Game extends Activity implements ServiceConnection {
    private Reports r=new Reports();
    private BluetoothAdapter adapter;
    private HidService service;
    boolean active;
    private boolean bound;
    @Override public void onServiceConnected(ComponentName name,IBinder binder){
        service=((HidService.Local)binder).get();
        r=service.r;
        service.attach(this);
        if(active)start();
    }
    @Override public void onServiceDisconnected(ComponentName name){
        service=null;r=new Reports();clearInput();show("연결 끊김");
    }
    @Override protected void onDestroy(){
        if(service!=null)service.detach(this);
        if(bound)unbindService(this);
        service=null;
        super.onDestroy();
    }
    private RemoteInputOverlay overlay;
    private TextView status;
    private static final String CONNECT=android.Manifest.permission.BLUETOOTH_CONNECT;

    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ControlLayer root=new ControlLayer(this);
        root.setBackgroundColor(0xff10171f);
        setContentView(root);
        View track=new View(this);
        track.setOnTouchListener(trackInput);
        root.addView(track,new FrameLayout.LayoutParams(-1,-1));
        status=new TextView(this);
        status.setTextColor(0xff9cead6);
        status.setTextSize(12);
        status.setPadding(28,14,28,14);
        status.setOnClickListener(v->devices());
        status.setOnLongClickListener(v->{
            String info=service!=null&&service.outbox!=null?service.outbox.stats():"태블릿을 먼저 연결하세요.";
            new AlertDialog.Builder(this).setTitle("입력 지연 측정").setMessage(info).setPositiveButton("확인",null).show();
            return true;
        });
        root.addView(status,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        overlay=new RemoteInputOverlay(this,root,this::key,this::release);
        root.overlay=overlay;
        adapter=getSystemService(BluetoothManager.class).getAdapter();
        bound=bindService(new Intent(this,HidService.class),this,BIND_AUTO_CREATE);
        if(Build.VERSION.SDK_INT>=33&&b==null&&!getPreferences(0).getBoolean("asked",false)){
            getPreferences(0).edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{CONNECT,android.Manifest.permission.POST_NOTIFICATIONS},1);
        }else if(!allowed())requestPermissions(new String[]{CONNECT},1);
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
    void start(){if(service!=null)service.start();}
    void devices(){
        release();
        if(adapter==null)return;
        if(!allowed()){requestPermissions(new String[]{CONNECT},1);return;}
        if(!adapter.isEnabled()){settings();return;}
        if(service==null||!service.ready){start();return;}
        BluetoothDevice host=service.host;
        ArrayList<BluetoothDevice> bonded=new ArrayList<>(adapter.getBondedDevices());
        ArrayList<String> items=new ArrayList<>();
        if(host!=null)items.add("연결 해제 · "+host.getName());
        else for(BluetoothDevice d:bonded)items.add(d.getName()+"   "+d.getAddress());
        items.add("블루투스 설정에서 페어링");
        new AlertDialog.Builder(this).setTitle("BlueMap · 태블릿 선택")
          .setItems(items.toArray(new String[0]),(d,i)->{
              if(i==items.size()-1){settings();return;}
              if(service==null||!service.ready||service.host!=host)return;
              if(host!=null){service.disconnect();return;}
              if(i<bonded.size())service.connect(bonded.get(i));
          }).setNegativeButton("닫기",null).show();
    }
    void settings(){startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS));}
    boolean send(int id,byte[] data){return service!=null&&service.send(id,data);}
    void clearInput(){trackInput.cancel();if(overlay!=null)overlay.releaseAll();r.reset();}
    void release(){if(service!=null)service.release();else clearInput();}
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
        if(service==null||service.host==null||!r.keys.isEmpty())return false;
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
        if(service!=null&&service.outbox!=null)
            service.outbox.touchTime.add((SystemClock.uptimeMillis()-e.getEventTime())*1000000L);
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
    private final Track trackInput=new Track();
    private final class Track implements View.OnTouchListener {
        private int owner=MotionEvent.INVALID_POINTER_ID;
        private final TrackMotion motion=new TrackMotion();
        void cancel(){owner=MotionEvent.INVALID_POINTER_ID;motion.cancelTap();}

        private void move(MotionEvent e,int index){
            // Historical samples can cross the click boundary and return in one frame.
            for(int i=0;motion.tapEligible&&i<e.getHistorySize();i++)
                motion.checkDistance(e.getHistoricalX(index,i),e.getHistoricalY(index,i));
            motion.move(e.getX(index),e.getY(index));
            if(motion.dx!=0||motion.dy!=0)sendOverlayMotion(motion.dx,motion.dy,0,0);
        }

        @Override public boolean onTouch(View v,MotionEvent e){
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    owner=e.getPointerId(0);
                    motion.begin(e.getX(0),e.getY(0),e.getEventTime(),
                            ViewConfiguration.get(Game.this).getScaledTouchSlop());
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    motion.cancelTap();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if(owner==MotionEvent.INVALID_POINTER_ID)break;
                    int index=e.findPointerIndex(owner);
                    if(index<0){cancel();break;}
                    move(e,index);
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                    if(e.getPointerId(e.getActionIndex())==owner)cancel();
                    break;
                case MotionEvent.ACTION_UP:
                    if(e.getPointerId(0)==owner){
                        move(e,0);
                        if(motion.clickAt(e.getEventTime())&&((r.mouse|r.volume)&1)==0){
                            key(-11,true);key(-11,false);
                        }
                    }
                    cancel();
                    break;
                case MotionEvent.ACTION_CANCEL:
                    cancel();
                    break;
            }
            return true;
        }
    }
}
