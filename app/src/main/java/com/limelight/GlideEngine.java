package com.limelight;

import android.content.Context;
import org.futo.ml.inference.SwipeDecoder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Owns a FUTO decoder and its native dictionary. All calls are serialized. */
final class GlideEngine {
    static final class Point {
        final float x,y,t;
        Point(float x,float y,float t){this.x=x;this.y=y;this.t=t;}
    }
    private static native long nativeCreate(String[] patterns,int[] frequencies);
    private static native void nativeFree(long pointer);
    private final Context context;
    private SwipeDecoder decoder;
    private long trie;
    private String dictionaryKey;
    private final Map<String,LinkedHashSet<String>> outputs=new LinkedHashMap<>();
    private final Map<String,Integer> frequencies=new LinkedHashMap<>();
    GlideEngine(Context context){this.context=context.getApplicationContext();}
    private static String pattern(String s){return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z]","");}
    private void add(String key,String word,int weight){
        key=pattern(key);
        if(key.isEmpty()||key.length()>80||word.isEmpty()||word.length()>120||word.indexOf('\n')>=0||word.indexOf('\r')>=0)return;
        outputs.computeIfAbsent(key,k->new LinkedHashSet<>()).add(word);
        frequencies.put(key,Math.max(frequencies.getOrDefault(key,0),Math.max(1,Math.min(255,weight))));
    }
    private void readWords(String asset,int base,boolean ranked)throws IOException{
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(context.getAssets().open(asset),StandardCharsets.UTF_8))){
            int rank=0;String line;while((line=reader.readLine())!=null){
                String word=line.trim();if(word.isEmpty()||word.startsWith("#"))continue;
                add(word,word,ranked?Math.max(20,base-rank++/100):base);
            }
        }
    }
    private File asset(String path)throws IOException{
        File file=new File(context.getFilesDir(),"futo-glide-v1/"+path);
        if(!file.isFile()||file.length()==0){
            File parent=file.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Asset directory");
            File tmp=new File(file.getPath()+".tmp");
            try(InputStream in=context.getAssets().open("glide/"+path);OutputStream out=new FileOutputStream(tmp)){
                byte[] b=new byte[16384];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
            }
            if(!tmp.renameTo(file))throw new IOException("Asset extraction failed");
        }return file;
    }
    private void init()throws IOException{
        if(decoder!=null)return;
        System.loadLibrary("moonmap_glide_trie");
        File model=asset("honorable_sturgeon/model_fp32.pte");asset("honorable_sturgeon/metadata.json");
        decoder=new SwipeDecoder(model.getAbsolutePath(),null,1,150,12,false,"f",null,null);
    }
    private void rebuild(boolean english,boolean code,String custom,float[] cx,float[] cy)throws IOException{
        String key=english+"|"+code+"|"+custom;
        if(key.equals(dictionaryKey)&&trie!=0){
            if(!decoder.setMode("abcdefghijklmnopqrstuvwxyz",cx,cy,null,null,null,null))throw new IOException("Layout rejected");
            return;
        }
        outputs.clear();frequencies.clear();
        // Custom spellings are presented first for a shared glide pattern.
        for(String line:custom.split("\\r?\\n")){
            String[] parts=line.trim().split("\\t",-1);if(parts[0].isEmpty())continue;
            String word=parts.length>1?parts[1]:parts[0];int f=230;
            if(parts.length>2)try{f=Integer.parseInt(parts[2]);}catch(NumberFormatException ignored){}
            add(parts[0],word,f);
        }
        if(code)readWords("glide/csharp.txt",185,false);
        if(english)readWords("glide/english.txt",145,true);
        String[] patterns=frequencies.keySet().toArray(new String[0]);int[] weights=new int[patterns.length];
        for(int i=0;i<patterns.length;i++)weights[i]=frequencies.get(patterns[i]);
        long replacement=nativeCreate(patterns,weights);
        if(replacement==0)throw new IOException("Could not build dictionary");
        if(!decoder.setMode("abcdefghijklmnopqrstuvwxyz",cx,cy,new long[]{replacement},null,null,null)){
            nativeFree(replacement);throw new IOException("Dictionary rejected");
        }
        if(trie!=0)nativeFree(trie);trie=replacement;dictionaryKey=key;
    }
    synchronized List<String> recognize(List<Point> path,float[] cx,float[] cy,boolean english,boolean code,String custom,boolean partial)throws IOException{
        if(path.size()<2)return Collections.emptyList();
        init();rebuild(english,code,custom,cx,cy);
        if(frequencies.isEmpty())return Collections.emptyList();
        int n=path.size();float[] x=new float[n],y=new float[n],t=new float[n];
        for(int i=0;i<n;i++){Point p=path.get(i);x[i]=p.x;y[i]=p.y;t[i]=i==0?0:Math.max(t[i-1]+.01f,p.t);}
        List<SwipeDecoder.Result> results=decoder.recognize(x,y,t,partial?8:12,partial?80:150,null);
        LinkedHashSet<String> words=new LinkedHashSet<>();
        for(SwipeDecoder.Result r:results){
            Set<String> mapped=outputs.get(r.getWord());if(mapped!=null&&!mapped.isEmpty())words.add(mapped.iterator().next());
            else if(r.getWord().matches("[a-z]+"))words.add(r.getWord());
        }
        for(SwipeDecoder.Result r:results){Set<String> mapped=outputs.get(r.getWord());if(mapped!=null)words.addAll(mapped);}
        ArrayList<String> list=new ArrayList<>(words);return list.subList(0,Math.min(4,list.size()));
    }
    synchronized void close(){if(decoder!=null){decoder.close();decoder=null;}if(trie!=0){nativeFree(trie);trie=0;}dictionaryKey=null;}
}
