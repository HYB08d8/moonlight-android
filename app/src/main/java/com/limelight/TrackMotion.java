package com.limelight;

final class TrackMotion {
    private float originX,originY,sentX,sentY,limitSquared;
    private long pressedAt;
    boolean tapEligible;
    int dx,dy;

    void begin(float x,float y,long time,int slop){
        originX=sentX=x;
        originY=sentY=y;
        pressedAt=time;
        limitSquared=(float)slop*slop;
        tapEligible=true;
        dx=dy=0;
    }

    void cancelTap(){tapEligible=false;}

    void checkDistance(float x,float y){
        float a=x-originX,b=y-originY;
        if(a*a+b*b>=limitSquared)cancelTap();
    }

    void move(float x,float y){
        checkDistance(x,y);
        // Relative HID motion is independent of click eligibility. Keep fractional remainders.
        dx=(int)(x-sentX);
        dy=(int)(y-sentY);
        sentX+=dx;
        sentY+=dy;
    }

    boolean clickAt(long time){return tapEligible&&time-pressedAt<300;}
}
