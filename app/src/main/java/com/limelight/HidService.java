package com.limelight;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import java.util.List;

// The main thread owns input state. The writer only sees immutable report snapshots.
public final class HidService extends Service implements BluetoothProfile.ServiceListener {
    private final HandlerThread thread=new HandlerThread("BlueMap-HID",android.os.Process.THREAD_PRIORITY_DISPLAY);
    private Handler writer;
    HidOutbox outbox;
    private void closeWriter(){
        if(outbox!=null){outbox.close();outbox=null;}
    }
    final Reports r=new Reports();
    private BluetoothAdapter adapter;
    private BluetoothHidDevice hid;
    BluetoothDevice host;
    boolean ready;
    private boolean registering, binding, destroyed, foreground;
    private final Handler main=new Handler(Looper.getMainLooper());
    private long lastFailure;
    private static final String CHANNEL="hid";
    private static final String STOP="com.limelight.STOP_HID";
    private String message="HID 준비 중";
    private Game screen;
    final class Local extends Binder { HidService get(){return HidService.this;} }
    private final Local binder=new Local();
    @Override public IBinder onBind(Intent intent){return binder;}
    @Override public void onCreate(){
        super.onCreate();
        thread.start();writer=new Handler(thread.getLooper());
        adapter=getSystemService(BluetoothManager.class).getAdapter();
        NotificationChannel channel=new NotificationChannel(CHANNEL,"Bluetooth 연결",NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }
    void attach(Game game){screen=game;show(message);}
    void detach(Game game){if(screen==game)screen=null;}
    void show(String msg){message=msg;if(screen!=null)screen.show(msg);}
    boolean allowed(){
        return Build.VERSION.SDK_INT<31||checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;
    }
    private boolean keepAlive(String label){
        int flags=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Game.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),flags);
        PendingIntent end=PendingIntent.getService(this,1,new Intent(this,HidService.class).setAction(STOP),flags);
        Notification n=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_bluemap)
            .setContentTitle("BlueMap · Bluetooth").setContentText(label)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(new Notification.Action.Builder(null,"연결 해제",end).build()).build();
        try{
            if(!foreground)startService(new Intent(this,HidService.class));
            startForeground(42,n);
            foreground=true;
            return true;
        }catch(IllegalStateException|SecurityException e){
            stopSelf();show("연결 유지 실패 · 앱을 열고 다시 시도");return false;
        }
    }
    @Override public int onStartCommand(Intent i,int flags,int startId){
        if(i!=null&&STOP.equals(i.getAction()))disconnect();
        if(!foreground)stopSelf(startId);
        return START_NOT_STICKY;
    }
    private final Runnable timeout=()->{if(host==null)disconnect();};
    private void endSession(){
        closeWriter();
        main.removeCallbacks(timeout);
        if(foreground){foreground=false;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
    }
    private BluetoothDevice pending;
    void connect(BluetoothDevice d){
        if(!ready||hid==null||host!=null||pending!=null||!allowed())return;
        if(!keepAlive("태블릿 연결 중"))return;
        pending=d;
        if(hid.connect(d)){show("연결 중");main.postDelayed(timeout,30000);}
        else{pending=null;endSession();show("연결 실패");}
    }
    void disconnect(){
        BluetoothDevice d=host!=null?host:pending;
        closeWriter();
        release();host=pending=null;
        BluetoothHidDevice link=hid;
        if(d!=null&&link!=null&&allowed())writer.post(()->{
            Reports neutral=new Reports();
            try{
                link.sendReport(d,1,neutral.keyboard());
                link.sendReport(d,2,neutral.pointer(0,0,0,0));
                link.sendReport(d,3,neutral.pad);
                link.disconnect(d);
            }catch(SecurityException|IllegalStateException ignored){}
        });
        endSession();show("태블릿 선택");
    }
    void release(){
        if(outbox!=null)outbox.clear();
        if(screen!=null)screen.clearInput();
        r.reset();
        send(1,r.keyboard());send(2,r.pointer(0,0,0,0));send(3,r.pad);
    }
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
        if(destroyed){adapter.closeProfileProxy(p,proxy);return;}
        hid=(BluetoothHidDevice)proxy;
        if(screen!=null&&screen.active)start();
    }
    @Override public void onServiceDisconnected(int p){
        hid=null;host=pending=null;endSession();binding=ready=registering=false;release();show("연결 끊김 · 재시도");
    }
    @Override public void onDestroy(){
        closeWriter();thread.quitSafely();
        destroyed=true;screen=null;main.removeCallbacks(timeout);
        if(hid!=null){
            if(allowed()&&(ready||registering))hid.unregisterApp();
            adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE,hid);
            hid=null;
        }
        super.onDestroy();
    }
    private final BluetoothHidDevice.Callback callback=new BluetoothHidDevice.Callback(){
        @Override public void onAppStatusChanged(BluetoothDevice plugged,boolean registered){
            if(hid==null)return;
            registering=false; ready=registered;
            if(!ready){host=pending=null;endSession();release();show("등록 해제 · 재시도");return;}
            List<BluetoothDevice> connected=hid.getConnectedDevices();
            if(!connected.isEmpty()) connected(connected.get(0));
            else show("태블릿 선택");
        }
        @Override public void onConnectionStateChanged(BluetoothDevice device,int state){
            if(hid==null)return;
            if(state==BluetoothProfile.STATE_CONNECTED)connected(device);
            else if(state==BluetoothProfile.STATE_DISCONNECTED&&(device.equals(host)||(host==null&&device.equals(pending)))){
                host=pending=null;endSession();release();show("태블릿 선택");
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
        if(!foreground&&(screen==null||!screen.active)){hid.disconnect(d);return;}
        main.removeCallbacks(timeout);pending=null;
        if(!keepAlive(d.getName()+" · 연결됨")){hid.disconnect(d);endSession();return;}
        closeWriter();
        BluetoothHidDevice link=hid;
        outbox=new HidOutbox(task->writer.post(task),(id,bytes)->{
            try{
                if(link.sendReport(d,id,bytes))return true;
            }catch(SecurityException|IllegalStateException ignored){}
            long now=SystemClock.elapsedRealtime();
            if(now-lastFailure>2000){
                lastFailure=now;
                main.post(()->{if(d.equals(host)&&hid==link)show("전송 실패 · 연결 확인");});
            }
            return false;
        });
        host=d;release();show(d.getName()+" · 연결됨");
    }
    boolean send(int id,byte[] data){
        return outbox!=null&&outbox.offer(id,data);
    }
}
