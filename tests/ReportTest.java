package com.limelight;
import java.util.*;
import static com.limelight.Reports.*;
public class ReportTest {
public static void main(String[] args){
 Reports r=new Reports();
 assert r.pad[2]==8;
 r.keys.add(224);r.keys.add(4);r.keys.add(225);
 assert r.keyboard()[0]==3 && r.keyboard()[2]==4;
 r.keys.remove(224);assert r.keyboard()[0]==2;
 r.axes(-32768,32767,300,-32768);
 assert r.pad[3]==1&&r.pad[4]==-128&&r.pad[6]==-128&&r.pad[10]==127;
 r.button(6,true);r.button(9,true);assert r.pad[2]==1;
 r.button(6,false);assert r.pad[2]==2;
 r.button(9,false);assert r.pad[2]==8;
 r.button(15,true);r.button(16,true);assert r.pad[11]==-1&&r.pad[12]==-1;
 r.volume=1;r.mouse=2;assert Arrays.equals(r.pointer(205,-300,1,-1),new byte[]{3,127,-127,1,-1});
 r.reset();assert r.keys.isEmpty()&&r.pad[11]==0&&r.pad[2]==8&&r.pointer(0,0,0,0)[0]==0;
 int id=0,size=0,count=0,depth=0;int[] bits=new int[4];
 byte[] desc=descriptor();
 for(int i=0;i<desc.length;){int tag=desc[i++]&255;int len=tag&3;int v=0;
 for(int j=0;j<len;j++)v|=(desc[i++]&255)<<(j*8);
 switch(tag){case 0x85:id=v;break;case 0x75:size=v;break;case 0x95:count=v;break;case 0x81:bits[id]+=count*size;break;case 0xa1:depth++;break;case 0xc0:depth--;break;}
 }
 assert depth==0&&Arrays.equals(bits,new int[]{0,64,40,104});
 System.out.println("OK "+Arrays.toString(bits));
}
}
