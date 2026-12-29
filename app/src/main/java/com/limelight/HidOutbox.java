package com.limelight;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.Executor;

/** One serialized sender per connection. Never hold the queue lock across Bluetooth IPC. */
final class HidOutbox {
    interface Link { boolean write(int id,byte[] bytes); }
    private final Executor executor;
    private final Link link;
    private final ArrayDeque<Packet> queue=new ArrayDeque<>();
    private boolean running,closed;
    private byte[] lastPad;
    private int skipped,failures,peak;
    final Timing waitTime=new Timing(),writeTime=new Timing(),touchTime=new Timing();

    static final class Timing {
        private final long[] samples=new long[256];
        private int index,count;
        synchronized void add(long nanos){
            samples[index]=Math.max(0,nanos);
            index=(index+1)%samples.length;
            count=Math.min(samples.length,count+1);
        }
        synchronized String summary(){
            if(count==0)return "—";
            long[] values=Arrays.copyOf(samples,count);
            Arrays.sort(values);
            return String.format(Locale.US,"%.1f / %.1f ms",values[(count-1)/2]/1e6,values[(count*95-1)/100]/1e6);
        }
    }

    private static final class Packet {
        final int id;
        final byte[] data;
        final long time=System.nanoTime();
        Packet(int id,byte[] data){this.id=id;this.data=data.clone();}
        boolean merge(int next,byte[] b){
            if(id!=next)return false;
            if(id==3){
                // Only coalesce consecutive stick samples, never button edges or centering.
                if(data[0]!=b[0]||data[1]!=b[1]||data[2]!=b[2]||data[11]!=b[11]||data[12]!=b[12])return false;
                for(int i=3;i<=9;i+=2){
                    int old=(data[i+1]<<8)|(data[i]&255),nextAxis=(b[i+1]<<8)|(b[i]&255);
                    if(Integer.signum(old)!=Integer.signum(nextAxis))return false;
                }
                System.arraycopy(b,3,data,3,8);
                return true;
            }
            if(id==2){
                // Preserve clicks, wheel events, direction changes and signed byte range.
                if(data[0]!=b[0]||data[3]!=0||data[4]!=0||b[3]!=0||b[4]!=0||
                   (data[1]==0&&data[2]==0)||(b[1]==0&&b[2]==0))return false;
                for(int i=1;i<=2;i++)if(data[i]*b[i]<0||Math.abs(data[i]+b[i])>127)return false;
                data[1]+=b[1];data[2]+=b[2];return true;
            }
            return false;
        }
    }
    HidOutbox(Executor executor,Link link){this.executor=executor;this.link=link;}
    synchronized boolean offer(int id,byte[] data){
        if(closed)return false;
        if(id==3){
            if(Arrays.equals(lastPad,data)){skipped++;return true;}
            lastPad=data.clone();
        }
        Packet last=queue.peekLast();
        if(last!=null&&last.merge(id,data)){skipped++;return true;}
        queue.addLast(new Packet(id,data));
        peak=Math.max(peak,queue.size());
        if(!running){running=true;executor.execute(this::drain);}
        return true;
    }
    synchronized void clear(){queue.clear();lastPad=null;}
    synchronized void close(){closed=true;clear();}
    private void drain(){
        while(true){
            Packet packet;
            synchronized(this){
                packet=queue.pollFirst();
                if(packet==null){running=false;return;}
            }
            long start=System.nanoTime();
            boolean ok=link.write(packet.id,packet.data);
            long end=System.nanoTime();
            waitTime.add(start-packet.time);writeTime.add(end-start);
            if(!ok)synchronized(this){failures++;lastPad=null;}
        }
    }
    synchronized String stats(){
        return "최근 최대 256회 · 중앙값 / 95백분위\n\n터치 전달   "+touchTime.summary()+
            "\n전송 대기   "+waitTime.summary()+"\nHID 호출   "+writeTime.summary()+
            "\n\n이번 연결 · 최대 대기 "+peak+"건 · 병합/생략 "+skipped+"건 · 실패 "+failures+
            "건\n\n휴대폰 내부에서 측정한 값입니다. 무선 전송과 태블릿, 원격 PC의 처리 시간은 포함되지 않습니다.";
    }
}
