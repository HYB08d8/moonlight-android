package com.limelight;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.EditText;
import android.widget.ScrollView;
import java.util.HashSet;
import java.util.ArrayList;

final class RemoteInputOverlay {
    interface Sender { void send(int key, boolean down); }
    private final Game game;
    private final FrameLayout root;
    private final Sender sender;
    private final Runnable release;
    private final SharedPreferences prefs;
    private final HashSet<Integer> held = new HashSet<>();
    private final ArrayList<TextView> shortcuts = new ArrayList<>();
    private LinearLayout keyboard;
    private boolean editing;
    private int dp(float n) { return Math.round(n * game.getResources().getDisplayMetrics().density); }
    RemoteInputOverlay(Game game, FrameLayout root, Sender sender, Runnable release) {
        this.game=game; this.root=root; this.sender=sender; this.release=release;
        prefs=game.getSharedPreferences("RemoteInput", Context.MODE_PRIVATE);
        TextView menu=button("Input");
        FrameLayout.LayoutParams mp=new FrameLayout.LayoutParams(dp(65),dp(32),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        root.addView(menu,mp); menu.setOnClickListener(v->menu());
        buildKeyboard();
        loadShortcuts();
    }
    private TextView button(String label) {
        TextView v=new TextView(game); v.setText(label); v.setGravity(Gravity.CENTER);
        v.setTextColor(Color.WHITE); v.setTextSize(12); v.setBackgroundColor(0xb52c3440);
        v.setFocusable(false); return v;
    }
    private void down(int key) { if(held.add(key)) sender.send(key,true); }
    private void up(int key) { if(held.remove(key)) sender.send(key,false); }
    void releaseAll() { for(int k:new ArrayList<>(held)) up(k); }
    private void bind(TextView v,int[] keys, boolean movable, String id) {
        v.setOnTouchListener(new View.OnTouchListener() {
            float x,y,ox,oy; boolean pressed;
            public boolean onTouch(View view, MotionEvent e) {
                switch(e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x=e.getRawX(); y=e.getRawY(); ox=view.getX(); oy=view.getY();
                        pressed=!(editing && movable);
                        if(pressed) for(int k:keys) down(k);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if(!pressed && movable) {
                            view.setX(Math.max(0,Math.min(root.getWidth()-view.getWidth(),ox+e.getRawX()-x)));
                            view.setY(Math.max(0,Math.min(root.getHeight()-view.getHeight(),oy+e.getRawY()-y)));
                        }
                        return true;
                    case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                        if(pressed) { for(int i=keys.length-1;i>=0;i--) up(keys[i]); }
                        else if(movable) savePosition(view,id);
                        pressed=false; return true;
                }
                return true;
            }
        });
    }
    private void savePosition(View v,String id) {
        prefs.edit().putFloat(id+"x",v.getX()/Math.max(1,root.getWidth()-v.getWidth()))
            .putFloat(id+"y",v.getY()/Math.max(1,root.getHeight()-v.getHeight())).apply();
    }
    private void restorePosition(View v,String id) {
        if(prefs.contains(id+"x")) v.post(()->{
            v.setX(prefs.getFloat(id+"x",0)*Math.max(0,root.getWidth()-v.getWidth()));
            v.setY(prefs.getFloat(id+"y",0)*Math.max(0,root.getHeight()-v.getHeight()));
        });
    }
    private void buildKeyboard() {
        keyboard=new LinearLayout(game); keyboard.setOrientation(LinearLayout.VERTICAL);
        keyboard.setPadding(dp(3),dp(3),dp(3),dp(3)); keyboard.setBackgroundColor(0xc918202a);
        keyboard.setClickable(true);
        TextView handle=button("Keyboard  •  drag");
        keyboard.addView(handle,new LinearLayout.LayoutParams(-1,dp(24)));
        handle.setOnTouchListener(new View.OnTouchListener(){
            float x,y,ox,oy;
            public boolean onTouch(View v,MotionEvent e){
                if(e.getActionMasked()==MotionEvent.ACTION_DOWN){x=e.getRawX();y=e.getRawY();ox=keyboard.getX();oy=keyboard.getY();return true;}
                if(e.getActionMasked()==MotionEvent.ACTION_MOVE){keyboard.setX(Math.max(0,Math.min(root.getWidth()-keyboard.getWidth(),ox+e.getRawX()-x)));keyboard.setY(Math.max(0,Math.min(root.getHeight()-keyboard.getHeight(),oy+e.getRawY()-y)));return true;}
                if(e.getActionMasked()==MotionEvent.ACTION_UP)savePosition(keyboard,"keyboard");
                return true;
            }
        });
        row("Esc F1 F2 F3 F4 F5 F6 F7 F8 F9 F10 F11 F12");
        row("1 2 3 4 5 6 7 8 9 0 - = Back");
        row("Tab Q W E R T Y U I O P [ ]");
        row("Caps A S D F G H J K L ; ' Enter");
        row("Shift Z X C V B N M , . / Up");
        row("Ctrl Alt Win Space Left Down Right Del Home End");
        int width=dp(prefs.getInt("keyboardWidth",480));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(width,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        root.addView(keyboard,lp); keyboard.setVisibility(View.GONE);
    }
    private void row(String labels) {
        LinearLayout row=new LinearLayout(game); keyboard.addView(row,new LinearLayout.LayoutParams(-1,dp(29)));
        for(String label:labels.split(" ")) {
            TextView v=button(label); LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,label.equals("Space")?3:1);
            lp.setMargins(dp(1),dp(1),dp(1),dp(1)); row.addView(v,lp);
            int key=key(label);
            if(label.equals("Ctrl")||label.equals("Shift")||label.equals("Alt")||label.equals("Win")){
                v.setOnClickListener(w->{if(held.contains(key)){up(key);v.setAlpha(1);}else{down(key);v.setAlpha(.55f);}});
            } else bind(v,new int[]{key},false,"");
        }
    }
    private static int key(String s) {
        switch(s.toUpperCase(java.util.Locale.ROOT)) {
            case "ESC":return KeyEvent.KEYCODE_ESCAPE;
            case "BACK":return KeyEvent.KEYCODE_DEL;
            case "DEL":return KeyEvent.KEYCODE_FORWARD_DEL;
            case "CTRL":return KeyEvent.KEYCODE_CTRL_LEFT;
            case "SHIFT":return KeyEvent.KEYCODE_SHIFT_LEFT;
            case "ALT":return KeyEvent.KEYCODE_ALT_LEFT;
            case "WIN":return KeyEvent.KEYCODE_META_LEFT;
            case "CAPS":return KeyEvent.KEYCODE_CAPS_LOCK;
            case "LEFT":return KeyEvent.KEYCODE_DPAD_LEFT;
            case "RIGHT":return KeyEvent.KEYCODE_DPAD_RIGHT;
            case "UP":return KeyEvent.KEYCODE_DPAD_UP;
            case "DOWN":return KeyEvent.KEYCODE_DPAD_DOWN;
            case "HOME":return KeyEvent.KEYCODE_MOVE_HOME;
            case "END":return KeyEvent.KEYCODE_MOVE_END;
            case "-":return KeyEvent.KEYCODE_MINUS;
            case "=":return KeyEvent.KEYCODE_EQUALS;
            case "[":return KeyEvent.KEYCODE_LEFT_BRACKET;
            case "]":return KeyEvent.KEYCODE_RIGHT_BRACKET;
            case ";":return KeyEvent.KEYCODE_SEMICOLON;
            case "'":return KeyEvent.KEYCODE_APOSTROPHE;
            case ",":return KeyEvent.KEYCODE_COMMA;
            case ".":return KeyEvent.KEYCODE_PERIOD;
            case "/":return KeyEvent.KEYCODE_SLASH;
            default:return KeyEvent.keyCodeFromString("KEYCODE_"+s.toUpperCase(java.util.Locale.ROOT));
        }
    }
    private int[] parse(String s) {
        String[] parts=s.split("\\+"); int[] result=new int[parts.length];
        for(int i=0;i<parts.length;i++){result[i]=key(parts[i].trim());if(result[i]==0)return null;} return result;
    }
    private void loadShortcuts() {
        for(TextView v:shortcuts)root.removeView(v); shortcuts.clear();
        String raw=prefs.getString("shortcuts","Esc;Ctrl+C;Ctrl+V;Alt+Tab");
        int i=0;
        for(String label:raw.split(";")){
            int[] keys=parse(label); if(keys==null)continue;
            String id="shortcut"+i; TextView v=button(label); int size=dp(prefs.getInt("shortcutSize",52));
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(size,dp(38),Gravity.TOP|Gravity.LEFT);
            lp.topMargin=dp(48+i*42);lp.leftMargin=dp(8);root.addView(v,lp);
            v.setAlpha(prefs.getFloat("shortcutAlpha",.85f));bind(v,keys,true,id);restorePosition(v,id);
            shortcuts.add(v);i++;
        }
    }
    private void menu() {
        release.run();
        String[] options={keyboard.getVisibility()==View.VISIBLE?"Hide keyboard":"Show keyboard",
            "Volume mouse: "+(prefs.getBoolean("volumeMouse",true)?"ON":"OFF"),
            editing?"Finish moving buttons":"Move shortcut buttons","Edit shortcut keys","Keyboard width / button size / opacity"};
        new AlertDialog.Builder(game).setTitle("Remote input").setItems(options,(d,i)->{
            if(i==0){boolean show=keyboard.getVisibility()!=View.VISIBLE;keyboard.setVisibility(show?View.VISIBLE:View.GONE);if(show){keyboard.bringToFront();restorePosition(keyboard,"keyboard");}}
            else if(i==1)prefs.edit().putBoolean("volumeMouse",!prefs.getBoolean("volumeMouse",true)).apply();
            else if(i==2)editing=!editing;
            else if(i==3){
                EditText input=new EditText(game);input.setSingleLine(false);input.setText(prefs.getString("shortcuts","Esc;Ctrl+C;Ctrl+V;Alt+Tab"));
                new AlertDialog.Builder(game).setTitle("Keys separated by ; (e.g. Ctrl+S;F5;Esc)").setView(input)
                    .setPositiveButton("Save",(a,b)->{prefs.edit().putString("shortcuts",input.getText().toString()).apply();loadShortcuts();}).setNegativeButton("Cancel",null).show();
            }else{
                EditText input=new EditText(game);input.setText(prefs.getInt("keyboardWidth",480)+","+prefs.getInt("shortcutSize",52)+","+Math.round(prefs.getFloat("shortcutAlpha",.85f)*100));
                new AlertDialog.Builder(game).setTitle("Keyboard dp, button dp, opacity %").setView(input).setPositiveButton("Save",(a,b)->{
                    try{String[] vals=input.getText().toString().split(",");int width=Math.max(240,Math.min(900,Integer.parseInt(vals[0].trim())));int size=Math.max(30,Math.min(150,Integer.parseInt(vals[1].trim())));float alpha=Math.max(.15f,Math.min(1f,Integer.parseInt(vals[2].trim())/100f));
                    prefs.edit().putInt("keyboardWidth",width).putInt("shortcutSize",size).putFloat("shortcutAlpha",alpha).apply();
                    keyboard.getLayoutParams().width=dp(width);keyboard.requestLayout();loadShortcuts();}catch(RuntimeException ignored){}
                }).setNegativeButton("Cancel",null).show();
            }
        }).show();
    }
}
