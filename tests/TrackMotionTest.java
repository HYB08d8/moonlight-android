package com.limelight;

public class TrackMotionTest {
    public static void main(String[] args){
        TrackMotion t=new TrackMotion();
        t.begin(100,200,0,20);
        t.move(101,199);
        assert t.dx==1&&t.dy==-1&&t.clickAt(100);
        for(int i=2;i<=21;i++){
            t.move(100+i,199);
            assert t.dx==1&&t.dy==0;
        }
        t.move(100,200);
        assert !t.clickAt(150);
        t.begin(800,20,200,20);
        t.move(800.5f,20);
        assert t.dx==0;
        t.move(801.25f,20);
        assert t.dx==1&&t.dy==0;
        assert t.clickAt(499)&&!t.clickAt(500);
        t.cancelTap();
        t.move(803,20);
        assert t.dx==2&&!t.clickAt(220);
        t.begin(50,50,600,20);
        t.checkDistance(62,66);
        t.move(51,50);
        assert !t.clickAt(650)&&t.dx==1;
        System.out.println("Track motion and click checks passed");
    }
}
