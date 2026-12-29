package com.limelight;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.FrameLayout;

// Pin each pointer to the surface it started on, including when a key is held
// before a second finger lands on the trackpad through the keyboard gap.
final class ControlLayer extends FrameLayout {
    RemoteInputOverlay overlay;
    private int keys;
    ControlLayer(Context context){super(context);}

    @Override public boolean dispatchTouchEvent(MotionEvent e){
        int a=e.getActionMasked(),i=e.getActionIndex();
        if(a==MotionEvent.ACTION_DOWN)keys=0;
        int changed=1<<e.getPointerId(i);
        if((a==MotionEvent.ACTION_DOWN||a==MotionEvent.ACTION_POINTER_DOWN)&&overlay!=null
                &&overlay.ownsWideKey(e.getX(i),e.getY(i)))keys|=changed;
        if(keys==0)return super.dispatchTouchEvent(e);

        int all=0;
        for(int j=0;j<e.getPointerCount();j++)all|=1<<e.getPointerId(j);
        MotionEvent k=part(e,all,keys),other=part(e,all,all&~keys);
        try{
            if(k!=null)overlay.deliverWideKeys(k);
            if(other!=null)super.dispatchTouchEvent(other);
        }finally{
            if(k!=null)k.recycle();
            if(other!=null)other.recycle();
            if(a==MotionEvent.ACTION_CANCEL||a==MotionEvent.ACTION_UP)keys=0;
            else if(a==MotionEvent.ACTION_POINTER_UP)keys&=~changed;
        }
        return true;
    }

    static MotionEvent part(MotionEvent e,int all,int mask){
        mask&=all;
        if(mask==0)return null;
        if(mask==all)return MotionEvent.obtain(e);
        int n=Integer.bitCount(mask),action=e.getActionMasked(),changed=-1;
        MotionEvent.PointerProperties[] props=new MotionEvent.PointerProperties[n];
        MotionEvent.PointerCoords[] coords=new MotionEvent.PointerCoords[n];
        for(int i=0,j=0;i<e.getPointerCount();i++){
            if((mask&(1<<e.getPointerId(i)))==0)continue;
            if(i==e.getActionIndex())changed=j;
            e.getPointerProperties(i,props[j]=new MotionEvent.PointerProperties());
            e.getPointerCoords(i,coords[j]=new MotionEvent.PointerCoords());
            j++;
        }
        if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP){
            if(changed<0)action=MotionEvent.ACTION_MOVE;
            else if(n==1)action=action==MotionEvent.ACTION_POINTER_DOWN?MotionEvent.ACTION_DOWN:MotionEvent.ACTION_UP;
            else action|=changed<<MotionEvent.ACTION_POINTER_INDEX_SHIFT;
        }
        return MotionEvent.obtain(e.getDownTime(),e.getEventTime(),action,n,props,coords,
                e.getMetaState(),e.getButtonState(),e.getXPrecision(),e.getYPrecision(),
                e.getDeviceId(),e.getEdgeFlags(),e.getSource(),e.getFlags());
    }
}
