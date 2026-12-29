package com.limelight;

import java.util.*;

final class Reports {
    // Distinct report IDs share one classic Bluetooth HID registration.
    static final String HEX =
        "05010906a1018501050719e029e715002501750195088102750895018101"+
        "19002aE700150026E700750895068100050819012905750195059102750395019101c0"+
        "05010902a10185020901a10005091901290515002501750195058102750395018101"+
        "05010930093109381581257f750895038106050c0a380295018106c0c0"+
        "05010905a101850305091901291015002501750195108102"+
        "05010939150025073500463b01651475049501814265004500750495018101"+
        "093009310932093516018026ff7f751095048102"+
        "05 02 09 c5 09 c4 150026ff00750895028102c0";
    static byte[] descriptor(){
        String h=HEX.replace(" ","");
        byte[] b=new byte[h.length()/2];
        for(int i=0;i<b.length;i++) b[i]=(byte)Integer.parseInt(h.substring(2*i,2*i+2),16);
        return b;
    }
    final Set<Integer> keys=new LinkedHashSet<>();
    int mouse, volume, buttons, wheel, pan;
    final byte[] pad=new byte[13];
    Reports(){reset();}
    void reset(){
        keys.clear(); mouse=volume=buttons=wheel=pan=0;
        Arrays.fill(pad,(byte)0); pad[2]=8;
    }
    byte[] keyboard(){
        byte[] k=new byte[8]; int n=2;
        for(int u:keys){
            if(u>=224) k[0]|=1<<(u-224);
            else if(n<8) k[n++]=(byte)u;
        }
        return k;
    }
    static int clip(int v){return Math.max(-127,Math.min(127,v));}
    byte[] pointer(int x,int y,int w,int p){
        return new byte[]{(byte)(mouse|volume),(byte)clip(x),(byte)clip(y),(byte)clip(w),(byte)clip(p)};
    }
    static final int[] usages={1,2,4,5,7,8,0,0,0,0,12,11,14,15,13,0,0};
    int bit(int n){return (buttons>>n)&1;}
    void button(int i,boolean down){
        buttons=down?buttons|(1<<i):buttons&~(1<<i);
        int mask=0;
        for(int j=0;j<usages.length;j++) if(usages[j]!=0) mask|=bit(j)<<(usages[j]-1);
        pad[0]=(byte)mask; pad[1]=(byte)(mask>>8);
        int x=bit(9)-bit(7), y=bit(8)-bit(6);
        pad[2]=(byte)(new int[]{7,0,1,6,8,2,5,4,3}[(y+1)*3+x+1]);
        pad[11]=(byte)(255*bit(15)); pad[12]=(byte)(255*bit(16));
    }
    void axes(int... a){
        for(int i=0;i<4;i++){
            int n=Math.max(-32767,Math.min(32767,(i%2==0)?a[i]:-a[i]));
            pad[3+2*i]=(byte)n; pad[4+2*i]=(byte)(n>>8);
        }
    }
}
