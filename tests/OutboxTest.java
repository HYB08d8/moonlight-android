package com.limelight;

import java.util.*;

public class OutboxTest {
    public static void main(String[] args){
        ArrayDeque<Runnable> jobs=new ArrayDeque<>();
        List<byte[]> sent=new ArrayList<>();
        HidOutbox box=new HidOutbox(jobs::add,(id,b)->sent.add(b));
        Reports r=new Reports();
        for(int i=0;i<500;i++)box.offer(3,r.pad);
        r.axes(120,0,0,0);box.offer(3,r.pad);
        r.axes(230,0,0,0);box.offer(3,r.pad);
        r.button(0,true);box.offer(3,r.pad);
        r.button(0,false);box.offer(3,r.pad);
        r.axes(0,0,0,0);box.offer(3,r.pad);
        for(int i=0;i<200;i++)box.offer(2,r.pointer(1,0,0,0));
        r.mouse=1;box.offer(2,r.pointer(0,0,0,0));
        r.mouse=0;box.offer(2,r.pointer(0,0,0,0));
        r.keys.add(4);box.offer(1,r.keyboard());
        r.keys.clear();box.offer(1,r.keyboard());
        assert jobs.size()==1;
        jobs.remove().run();
        assert sent.size()==11;
        assert sent.get(0)[3]==0&&(sent.get(1)[3]&255)==230;
        assert sent.get(2)[0]==1&&sent.get(3)[0]==0&&sent.get(4)[3]==0;
        assert sent.get(5)[1]==127&&sent.get(6)[1]==73;
        assert sent.get(7)[0]==1&&sent.get(8)[0]==0;
        assert sent.get(9)[2]==4&&sent.get(10)[2]==0;
        box.offer(2,r.pointer(40,0,0,0));box.close();
        jobs.remove().run();assert sent.size()==11&&!box.offer(1,r.keyboard());
        System.out.println("Outbox tests passed");
    }
}
