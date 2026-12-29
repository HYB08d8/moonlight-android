package com.limelight;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.CheckBox;
import android.widget.Button;
import android.text.InputType;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;
import java.util.UUID;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

final class RemoteInputOverlay {
    interface Sender { void send(int key, boolean down); }
    private final Game game;
    private final FrameLayout layer;
    private final Sender sender;
    private final Runnable release;
    private final SharedPreferences prefs;
    private final HashMap<Integer,Integer> held = new HashMap<>();
    private final HashSet<Integer> locked = new HashSet<>();
    private final HashSet<String> toggledShortcuts = new HashSet<>();
    private static final String LOCAL_LANGUAGE_ACTION = "Keyboard language (local)";
    // Drawing and input are confined to the UI thread.
    private final Paint controlPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] combinedAxes = new float[4];
    private static final String KEY_PREVIEW_ENABLED = "kb13_show_preview";
    private static final String AUTO_RELEASE_MODIFIERS = "kb13_toggle_auto_release";
    private final ArrayList<View> controls = new ArrayList<>(), shortcuts = new ArrayList<>();
    private final ArrayList<Shortcut> shortcutModels = new ArrayList<>();
    private final Keyboard keyboard;
    private final View editFrame;
    private final ArrayList<View> visibilityButtons=new ArrayList<>();
    private static final String VISIBILITY_ACTION="Visibility";
    private static final String VISIBILITY_MIGRATED="visibilityButtonMigrated";
    private static final String WIDE_LAYOUT="kb13_wide", WIDE_GAP="kb13_wide_gap";
    private static final String DOUBLE_NUMBERS="kb13_double_numbers", DIRECT_TEXT="kb13_direct_text";
    private static final String SETTINGS_ENGLISH="settingsEnglish";
    private boolean directText(){return false;}
    private boolean expandedKeyboard(){return prefs.getBoolean(DOUBLE_NUMBERS,false)||prefs.getBoolean("kb13_glide_enabled",false);}
    private String tr(String text){return prefs.getBoolean(SETTINGS_ENGLISH,false)?text:RemoteInputStrings.ko(text);}
    private String[] tr(String[] values){String[] out=values.clone();for(int i=0;i<out.length;i++)out[i]=tr(out[i]);return out;}
    private String actionCaption(Shortcut m){return m.label.isEmpty()?tr(m.caption()):m.label;}
    private static final int EDIT_MODE_COLOR=0xffffa43b;
    private static final String TEXT_RGB="globalTextRgb20",TEXT_ALPHA="globalTextAlpha20",TEXT_SIZE="globalTextSize20",TEXT_BOLD="globalTextBold20",GLOBAL_ROUNDING="globalRoundness20";
    private static final String TEXT_IGNORE_ALPHA="globalTextIgnoreButtonAlpha21";
    private static final String GLOBAL_RGB="globalButtonRgb22",GLOBAL_USE_RGB="globalUseButtonRgb22",
        GLOBAL_USE_OUTLINE="globalUseOutline22",GLOBAL_OUTLINE_ENABLED="globalOutlineEnabled22",
        GLOBAL_OUTLINE_RGB="globalOutlineRgb22",GLOBAL_OUTLINE_WIDTH="globalOutlineWidth22",
        SNAP_UNIT="globalSnapDp22";
    private static final String KB_TEXT="kb13_text",KB_TEXT_IGNORE_ALPHA="kb13_textIgnoreKeyAlpha",KB_TEXT_AUTO="kb13_textAutoColor",KB_TEXT_BOLD="kb13_textBold",KB_TEXT_SIZE="kb13_textSize";
    private static final String KB_FRAME="kb13_frame",KB_KEY_OUTLINE="kb13_keyOutline";
    private TextView editButton, keyboardButton;
    private boolean editing, hidden, keyboardOpen, caps, korean;
    private View editTarget;
    private int editPointer=-1, pinchPointer=-1;
    private boolean editDragged, editCorner, editPinch;
    private float editX,editY,editOX,editOY,editW,editH,pinchDX,pinchDY,pinchCX,pinchCY;
    private long editStarted;
    private int dp(float n) { return Math.round(n * game.getResources().getDisplayMetrics().density); }
    private static float clamp(float n,float min,float max) { return Math.max(min,Math.min(Math.max(min,max),n)); }

    RemoteInputOverlay(Game game, FrameLayout root, Sender sender, Runnable release) {
        this.game=game; this.sender=sender; this.release=release;
        prefs=game.getSharedPreferences("RemoteInput", Context.MODE_PRIVATE);
        initTemplates();
        // Controls must be siblings of StreamView, not inside a full-screen child.
        // A full-screen child with an existing touch target can swallow subsequent fingers.
        layer=root;
        layer.setMotionEventSplittingEnabled(true);
        keyboard=new Keyboard();
        layer.addView(keyboard,new FrameLayout.LayoutParams(1,1,Gravity.TOP|Gravity.LEFT));
        keyboard.setVisibility(View.GONE);
        keyboard.attachPreview();
        keyboardButton=button("⌨");
        keyboardButton.setContentDescription(tr("Toggle floating keyboard"));
        addControl(keyboardButton,"keyboardToggle",40,36,.08f,1,this::toggleKeyboard,null,true);
        TextView settings=button("⚙");
        settings.setContentDescription(tr("Remote Input Settings"));
        addControl(settings,"settings",40,36,.98f,0,this::menu,null,true);
        editButton=button("✥");
        editButton.setContentDescription(tr("Edit button positions"));
        addControl(editButton,"edit",40,36,.91f,0,()->setEditing(!editing),null,true);
        editFrame=new View(game){
            private final Paint framePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){
                float stroke=dp(3),inset=stroke/2;
                framePaint.setStyle(Paint.Style.STROKE);framePaint.setStrokeWidth(stroke);
                framePaint.setColor(EDIT_MODE_COLOR);
                c.drawRect(inset,inset,getWidth()-inset,getHeight()-inset,framePaint);
            }
        };
        editFrame.setClickable(false);editFrame.setFocusable(false);
        editFrame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        editFrame.setVisibility(View.GONE);
        layer.addView(editFrame,new FrameLayout.LayoutParams(-1,-1,Gravity.TOP|Gravity.LEFT));
        readShortcuts();loadShortcuts();
        layer.addOnLayoutChangeListener((v,l,t,right,b,ol,ot,or,ob)->{
            if(right-l!=or-ol || b-t!=ob-ot)restoreAll();
        });
        layer.post(this::restoreAll);
    }
    private TextView button(String label) {
        TextView v=new TextView(game);v.setText(label);v.setGravity(Gravity.CENTER);
        v.setTextColor(Color.WHITE);v.setTextSize(12);v.setFocusable(false);
        v.setPadding(0,0,0,0);v.setSingleLine(true);
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xc52c3440);bg.setCornerRadius(dp(5));
        v.setBackground(bg);return v;
    }
    private static boolean wheelKey(int k){return k<=WHEEL_UP&&k>=WHEEL_RIGHT;}
    private boolean hasHeldWheel(){
        for(int k=WHEEL_UP;k>=WHEEL_RIGHT;k--)if(held.containsKey(k))return true;
        return false;
    }
    private void sendWheelKey(int k){
        game.sendOverlayMotion(0,0,k==WHEEL_UP?WHEEL_DELTA:k==WHEEL_DOWN?-WHEEL_DELTA:0,
                k==WHEEL_RIGHT?WHEEL_DELTA:k==WHEEL_LEFT?-WHEEL_DELTA:0);
    }
    // Discrete wheel buttons send a notch immediately and repeat while held.
    private final Runnable wheelButtonTicker=new Runnable(){
        @Override public void run(){
            for(int k=WHEEL_UP;k>=WHEEL_RIGHT;k--)if(held.containsKey(k))sendWheelKey(k);
            if(hasHeldWheel())layer.postDelayed(this,200);
        }
    };
    private void down(int k) {
        if(k==0)return;
        keyboard.invalidateCorrection();
        if(k!=KeyEvent.KEYCODE_SHIFT_LEFT&&k!=KeyEvent.KEYCODE_SHIFT_RIGHT)keyboard.finishComposition();
        boolean wheel=wheelKey(k),startWheel=wheel&&!hasHeldWheel();
        int n=held.getOrDefault(k,0);held.put(k,n+1);
        if(n==0){
            if(wheel){sendWheelKey(k);if(startWheel)layer.postDelayed(wheelButtonTicker,200);}
            else sender.send(k,true);
        }
        if(k==KeyEvent.KEYCODE_SHIFT_LEFT||k==KeyEvent.KEYCODE_SHIFT_RIGHT)keyboard.invalidate();
    }
    private void up(int k) {
        int n=held.getOrDefault(k,0);if(n<=0)return;
        if(n==1){
            held.remove(k);
            if(wheelKey(k)){if(!hasHeldWheel())layer.removeCallbacks(wheelButtonTicker);}
            else sender.send(k,false);
        }else held.put(k,n-1);
        if(k==KeyEvent.KEYCODE_SHIFT_LEFT||k==KeyEvent.KEYCODE_SHIFT_RIGHT)keyboard.invalidate();
    }
    private void toggleLock(int key) {
        if(locked.remove(key))up(key);else{locked.add(key);down(key);}
        keyboard.invalidate();
    }
    // Release only the keyboard's latched references, never physically held keys.
    private void releaseToggledModifiers(){
        if(locked.isEmpty()||!prefs.getBoolean(AUTO_RELEASE_MODIFIERS,true))return;
        for(int key:locked)up(key);
        locked.clear();keyboard.invalidate();
    }
    void releaseAll() {
        for(View v:shortcuts)if(v instanceof Joystick)((Joystick)v).stop();
        layer.removeCallbacks(wheelButtonTicker);
        for(int k:new ArrayList<>(held.keySet()))if(!wheelKey(k))sender.send(k,false);
        held.clear();locked.clear();toggledShortcuts.clear();
        for(View v:shortcuts)if(v.isActivated()){v.setActivated(false);v.invalidate();}
        keyboard.cancelPointers();keyboard.invalidate();
    }
    private static class Position {
        final String id;final float x,y;final int width,height;
        Position(String id,float x,float y,int width,int height){this.id=id;this.x=x;this.y=y;this.width=width;this.height=height;}
    }
    private void addControl(View v,String id,int width,int height,float x,float y,Runnable action,int[] keys,boolean hideable) {
        v.setTag(new Position(id,x,y,dp(width),dp(height)));
        layer.addView(v,new FrameLayout.LayoutParams(prefs.getInt("size3_"+id+"w",dp(width)),prefs.getInt("size3_"+id+"h",dp(height)),Gravity.TOP|Gravity.LEFT));
        if(hideable)controls.add(v);
        bindControl(v,action,keys);applyStyle(v);v.post(()->restore(v));
    }
    // Anchor is a screen point and the matching point on the control.
    // Store offsets and sizes in density-independent units so edge margins survive
    // a change of resolution, density or aspect ratio. Legacy positions migrate once.
    private static final String[] ANCHOR_NAMES={"Top left","Top","Top right","Left","Right","Bottom left","Bottom","Bottom right"};
    private static final String[] ANCHOR_ICONS={"↖","↑","↗","←","→","↙","↓","↘"};
    private static final float[] ANCHOR_X={0,.5f,1,0,1,0,.5f,1},ANCHOR_Y={0,0,0,.5f,.5f,1,1,1};
    private float density(){return game.getResources().getDisplayMetrics().density;}
    private String anchorKey(Position p){return "anchor11_"+p.id+"_";}
    private int nearestAnchor(float x,float y,int w,int h){
        float fx=clamp(x/Math.max(1,layer.getWidth()-w),0,1),fy=clamp(y/Math.max(1,layer.getHeight()-h),0,1);
        int best=0;float score=Float.MAX_VALUE;
        for(int i=0;i<8;i++){float dx=fx-ANCHOR_X[i],dy=fy-ANCHOR_Y[i],d=dx*dx+dy*dy;if(d<score){best=i;score=d;}}
        return best;
    }
    private int anchorOf(View v){
        Position p=(Position)v.getTag();
        String key=anchorKey(p)+"point";
        if(prefs.contains(key))return Math.max(0,Math.min(7,prefs.getInt(key,0)));
        return nearestAnchor(v.getX(),v.getY(),v.getLayoutParams().width,v.getLayoutParams().height);
    }
    private float anchorBaseX(int a,int w){return ANCHOR_X[a]*Math.max(0,layer.getWidth()-w);}
    private float anchorBaseY(int a,int h){return ANCHOR_Y[a]*Math.max(0,layer.getHeight()-h);}
    private void restore(View v) {
        if(v.getParent()!=layer)return;
        Position p=(Position)v.getTag();String k=anchorKey(p);
        int rawW=prefs.contains(k+"w")?dp(prefs.getFloat(k+"w",p.width/density())):prefs.getInt("size3_"+p.id+"w",p.width);
        int rawH=prefs.contains(k+"h")?dp(prefs.getFloat(k+"h",p.height/density())):prefs.getInt("size3_"+p.id+"h",p.height);
        int w=Math.min(Math.max(1,rawW),layer.getWidth()),h=Math.min(Math.max(1,rawH),layer.getHeight());
        if(w<=0||h<=0)return;
        if(v.getLayoutParams().width!=w||v.getLayoutParams().height!=h){
            v.getLayoutParams().width=w;v.getLayoutParams().height=h;v.requestLayout();
        }
        if(prefs.contains(k+"point")){
            int a=anchorOf(v);
            v.setX(clamp(anchorBaseX(a,w)+prefs.getFloat(k+"x",0)*density(),0,layer.getWidth()-w));
            v.setY(clamp(anchorBaseY(a,h)+prefs.getFloat(k+"y",0)*density(),0,layer.getHeight()-h));
        }else{
            v.setX(clamp(prefs.getFloat("pos2_"+p.id+"x",p.x),0,1)*Math.max(0,layer.getWidth()-w));
            v.setY(clamp(prefs.getFloat("pos2_"+p.id+"y",p.y),0,1)*Math.max(0,layer.getHeight()-h));
            int a=nearestAnchor(v.getX(),v.getY(),w,h);
            prefs.edit().putInt(k+"point",a).putFloat(k+"w",rawW/density()).putFloat(k+"h",rawH/density()).apply();
            save(v);
        }
    }
    private void save(View v) {
        Position p=(Position)v.getTag();String k=anchorKey(p);
        int w=v.getLayoutParams().width,h=v.getLayoutParams().height,a=anchorOf(v);
        prefs.edit().putInt(k+"point",a)
            .putFloat(k+"x",storedDp(v.getX()-anchorBaseX(a,w)))
            .putFloat(k+"y",storedDp(v.getY()-anchorBaseY(a,h)))
            .putFloat("pos2_"+p.id+"x",v.getX()/Math.max(1,layer.getWidth()-w))
            .putFloat("pos2_"+p.id+"y",v.getY()/Math.max(1,layer.getHeight()-h)).apply();
    }
    private void restoreAll() {
        if(layer.getWidth()==0||layer.getHeight()==0)return;
        for(View v:controls)restore(v);keyboard.restore();
    }
    private int snapUnit(){return Math.max(0,Math.min(100,prefs.getInt(SNAP_UNIT,0)));}
    private float snapDp(float value){
        int step=snapUnit();
        return step==0?value:(float)(Math.copySign(Math.floor(Math.abs(value)/step+.5),value)*step);
    }
    // Use anchor-relative dp coordinates. Screen-edge clamping takes priority over the grid.
    private float snapPosition(float value,float base,float maximum){
        if(snapUnit()>0)value=base+snapDp((value-base)/density())*density();
        return clamp(value,0,maximum);
    }
    private int snappedDimension(float value,int maximum){
        int minimum=Math.min(dp(20),maximum);
        if(snapUnit()>0){
            float step=snapUnit()*density();
            float first=(float)Math.ceil(minimum/step),last=(float)Math.floor(maximum/step);
            if(first<=last)value=clamp(Math.round(value/step),first,last)*step;
            else value=snapDp(value/density())*density();
        }
        return Math.round(clamp(value,minimum,maximum));
    }
    private float storedDp(float pixels){
        float raw=pixels/density(),snapped=snapDp(raw);
        return snapUnit()>0&&Math.abs(pixels-snapped*density())<=.51f?snapped:raw;
    }
    private void move(View v,float x,float y) {
        int w=v.getLayoutParams().width,h=v.getLayoutParams().height;
        if(v.getTag() instanceof Position){
            int a=anchorOf(v);
            v.setX(snapPosition(x,anchorBaseX(a,w),layer.getWidth()-w));
            v.setY(snapPosition(y,anchorBaseY(a,h),layer.getHeight()-h));
        }else{
            // The separately configured floating keyboard is not a button.
            v.setX(clamp(x,0,layer.getWidth()-w));v.setY(clamp(y,0,layer.getHeight()-h));
        }
    }
    private void resizeControl(View v,float w,float h) {
        int iw=snappedDimension(w,layer.getWidth());
        int ih=snappedDimension(h,layer.getHeight());
        v.getLayoutParams().width=iw;v.getLayoutParams().height=ih;v.requestLayout();
        move(v,v.getX(),v.getY());
        Position p=(Position)v.getTag();
        prefs.edit().putInt("size3_"+p.id+"w",iw).putInt("size3_"+p.id+"h",ih)
            .putFloat(anchorKey(p)+"w",storedDp(iw)).putFloat(anchorKey(p)+"h",storedDp(ih)).apply();
        save(v);
    }
    private int globalAlpha(){return Math.round(clamp(prefs.getFloat("shortcutAlpha",.85f),0,1)*255);}
    private int globalTextRgb(){return prefs.getInt(TEXT_RGB,Color.WHITE)|0xff000000;}
    private int globalTextAlpha(){return Math.max(0,Math.min(255,prefs.getInt(TEXT_ALPHA,255)));}
    private int globalTextSize(){return Math.max(6,Math.min(48,prefs.getInt(TEXT_SIZE,12)));}
    private boolean globalTextBold(){return prefs.getBoolean(TEXT_BOLD,false);}
    private boolean globalTextIgnoresButtonAlpha(){return prefs.getBoolean(TEXT_IGNORE_ALPHA,true);}
    private int combinedAlpha(int textAlpha,int fillAlpha,boolean independent){return independent?textAlpha:Math.round(textAlpha*Math.max(0,Math.min(255,fillAlpha))/255f);}
    private int globalTextColor(View v){return withAlpha(globalTextRgb(),combinedAlpha(globalTextAlpha(),buttonAlpha(v),globalTextIgnoresButtonAlpha()));}
    private float globalTextPixels(){return android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,globalTextSize(),game.getResources().getDisplayMetrics());}
    private android.graphics.Typeface globalTextTypeface(){return globalTextBold()?android.graphics.Typeface.DEFAULT_BOLD:android.graphics.Typeface.DEFAULT;}
    private int globalRounding(){return Math.max(-1,Math.min(100,prefs.getInt(GLOBAL_ROUNDING,-1)));}
    private void applyLabelStyle(Paint paint,View v){
        paint.setColor(globalTextColor(v));paint.setTypeface(globalTextTypeface());paint.setTextSize(globalTextPixels());
    }
    private boolean defaultOverride(Position p){return p.id.equals("settings");}
    private boolean customAlpha(Position p){return prefs.getBoolean("style4_"+p.id+"_override",defaultOverride(p));}
    private boolean useGlobalRgb(){return prefs.getBoolean(GLOBAL_USE_RGB,false);}
    private int globalButtonRgb(){return prefs.getInt(GLOBAL_RGB,0xff2c3440)|0xff000000;}
    private int localButtonRgb(View v){
        Position p=(Position)v.getTag();
        if(p==null)return 0xff222c37;
        return prefs.getInt("style4_"+p.id+"_rgb",p.id.equals("eye")?0xff222c37:0xff2c3440)|0xff000000;
    }
    private int buttonRgb(View v){
        return useGlobalRgb()&&!prefs.getBoolean(styleKey(v)+"rgbOverride",false)?globalButtonRgb():localButtonRgb(v);
    }
    private int globalOutlineAlpha(){return prefs.getInt("globalOutlineAlpha9",255);}
    private boolean useGlobalOutline(){return prefs.getBoolean(GLOBAL_USE_OUTLINE,false);}
    private boolean globalOutlineEnabled(){return prefs.getBoolean(GLOBAL_OUTLINE_ENABLED,false);}
    private int globalOutlineRgb(){return prefs.getInt(GLOBAL_OUTLINE_RGB,Color.WHITE)|0xff000000;}
    private int globalOutlineWidth(){return Math.max(1,Math.min(12,prefs.getInt(GLOBAL_OUTLINE_WIDTH,2)));}
    private boolean inheritsOutline(View v){return useGlobalOutline()&&!prefs.getBoolean(styleKey(v)+"outlineStyleOverride",false);}
    private int buttonAlpha(View v){Position p=(Position)v.getTag();return customAlpha(p)?prefs.getInt("style4_"+p.id+"_a",255):globalAlpha();}
    private int withAlpha(int color,int a){return (color&0x00ffffff)|(Math.max(0,Math.min(255,a))<<24);}
    private String styleKey(View v){return "style4_"+((Position)v.getTag()).id+"_";}
    private boolean outlineEnabled(View v){return inheritsOutline(v)?globalOutlineEnabled():prefs.getBoolean(styleKey(v)+"outline",false);}
    private int outlineColor(View v){
        String k=styleKey(v);
        int rgb=inheritsOutline(v)?globalOutlineRgb():prefs.getInt(k+"outlineRgb",Color.WHITE);
        return withAlpha(rgb,prefs.getBoolean(k+"outlineOverride",false)?prefs.getInt(k+"outlineA",255):globalOutlineAlpha());
    }
    private float outlineWidth(View v){return dp(inheritsOutline(v)?globalOutlineWidth():Math.max(1,Math.min(12,prefs.getInt(styleKey(v)+"outlineWidth",2))));}
    private float radius(View v,float w,float h){
        String k=styleKey(v);
        int global=globalRounding();
        int value=global>=0&&!prefs.getBoolean(k+"roundnessOverride",false)?global:prefs.getInt(k+"roundness",-1);
        return value<0?Math.min(dp(5),Math.min(w,h)/2):Math.min(w,h)*Math.min(100,value)/200f;
    }
    private void drawRectStyle(Canvas c,View v,float w,float h,boolean fill,boolean outline){
        Paint p=controlPaint;
        float radius=radius(v,w,h);
        if(fill){
            p.setColor(v==editButton&&editing?EDIT_MODE_COLOR:withAlpha(v.isActivated()?0xff527cab:buttonRgb(v),buttonAlpha(v)));p.setStyle(Paint.Style.FILL);
            c.drawRoundRect(0,0,w,h,radius,radius,p);
        }
        if(outline&&outlineEnabled(v)){
            float stroke=Math.min(outlineWidth(v),Math.min(w,h));
            float inset=stroke/2;
            p.setColor(outlineColor(v));p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(stroke);
            float r=Math.max(0,radius-inset);
            c.drawRoundRect(inset,inset,w-inset,h-inset,r,r,p);
        }
    }
    private void applyStyle(View v){
        // Never fade the entire View: fill/text and stroke have independent alpha.
        v.setAlpha(1f);
        if(v instanceof TextView){
            v.setBackground(new Drawable(){
                @Override public void draw(Canvas c){c.save();c.translate(getBounds().left,getBounds().top);drawRectStyle(c,v,getBounds().width(),getBounds().height(),true,true);c.restore();}
                @Override public void setAlpha(int alpha){}
                @Override public void setColorFilter(ColorFilter cf){}
                @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
            });
            if(v instanceof TextView){
                TextView label=(TextView)v;
                label.setTextColor(v==editButton&&editing?0xff212121:globalTextColor(v));
                label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,globalTextSize());
                label.setTypeface(globalTextTypeface());
            }
        }
        v.invalidate();
    }
    private void applyAllStyles(){for(View v:controls)applyStyle(v);}
    private LinearLayout column(){
        LinearLayout v=new LinearLayout(game);v.setOrientation(LinearLayout.VERTICAL);v.setPadding(dp(16),dp(8),dp(16),dp(16));return v;
    }
    private void heading(LinearLayout parent,String label){
        boolean first=parent.getChildCount()==0;
        if(!first){
            View separator=new View(game);
            separator.setBackgroundColor(0x30808080);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,dp(1)));
            lp.topMargin=dp(16);lp.bottomMargin=dp(12);parent.addView(separator,lp);
        }
        TextView t=new TextView(game);t.setText(tr(label));t.setTextSize(15);
        t.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);
        t.setPadding(0,first?dp(4):0,0,dp(8));parent.addView(t);
    }
    private SeekBar slider(LinearLayout parent,String label,int max,int value){
        LinearLayout row=new LinearLayout(game);row.setGravity(Gravity.CENTER_VERTICAL);
        TextView name=new TextView(game);name.setText(tr(label));name.setTextSize(13);row.addView(name,new LinearLayout.LayoutParams(dp(92),dp(32)));
        SeekBar bar=new SeekBar(game);bar.setMax(Math.max(1,max));bar.setProgress(Math.max(0,Math.min(max,value)));row.addView(bar,new LinearLayout.LayoutParams(0,dp(32),1));
        TextView num=new TextView(game);num.setText(String.valueOf(bar.getProgress()));num.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        num.setPadding(dp(4),0,dp(4),0);num.setContentDescription(tr(label));
        num.setOnClickListener(v->{
            if(!bar.isEnabled())return;
            EditText input=new EditText(game);input.setSingleLine(true);input.setInputType(InputType.TYPE_CLASS_NUMBER);
            input.setText(String.valueOf(bar.getProgress()));input.selectAll();
            AlertDialog dialog=new AlertDialog.Builder(game).setTitle(tr(label)+" (0–"+bar.getMax()+")").setView(input)
                .setPositiveButton(tr("OK"),null).setNegativeButton(tr("Cancel"),null).create();
            dialog.setOnShowListener(d->{input.requestFocus();dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{try{long n=Long.parseLong(input.getText().toString().trim());bar.setProgress((int)Math.max(0,Math.min(bar.getMax(),n)));dialog.dismiss();}catch(NumberFormatException e){input.setError(tr("Enter a number"));}});});dialog.show();
        });
        row.addView(num,new LinearLayout.LayoutParams(dp(48),dp(32)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int n,boolean user){num.setText(String.valueOf(n));}
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
        });
        parent.addView(row);return bar;
    }
    private ScrollView scroll(LinearLayout body){ScrollView s=new ScrollView(game);s.setFillViewport(false);s.addView(body);return s;}
    private final class AnchorEditor {
        int selected;
        final EditText offsetX,offsetY;
        final SeekBar width,height;
        final Button[] buttons=new Button[8];
        AnchorEditor(LinearLayout body,View v){
            heading(body,"Anchor & layout");
            selected=anchorOf(v);
            for(int row=0;row<3;row++){
                LinearLayout line=new LinearLayout(game);
                for(int col=0;col<3;col++){
                    int slot=row*3+col;
                    if(slot==4){View blank=new View(game);line.addView(blank,new LinearLayout.LayoutParams(0,dp(40),1));continue;}
                    final int a=slot<4?slot:slot-1;
                    Button b=new Button(game);b.setAllCaps(false);b.setTextSize(12);b.setPadding(0,0,0,0);
                    b.setText(ANCHOR_ICONS[a]+" "+tr(ANCHOR_NAMES[a]));buttons[a]=b;
                    line.addView(b,new LinearLayout.LayoutParams(0,dp(44),1));
                    b.setOnClickListener(view->select(a));
                }
                body.addView(line);
            }
            TextView note=new TextView(game);note.setText(tr("Offsets are in dp from the selected anchor. +X = right, +Y = down.")+(snapUnit()>0?tr(" Snap: ")+snapUnit()+" dp.":""));note.setTextSize(12);body.addView(note);
            width=slider(body,"Width (dp)",Math.max(1,(int)(layer.getWidth()/density())),Math.round(v.getLayoutParams().width/density()));
            height=slider(body,"Height (dp)",Math.max(1,(int)(layer.getHeight()/density())),Math.round(v.getLayoutParams().height/density()));
            offsetX=offsetField(body,"Offset X (dp)",(v.getX()-anchorBaseX(selected,v.getLayoutParams().width))/density());
            offsetY=offsetField(body,"Offset Y (dp)",(v.getY()-anchorBaseY(selected,v.getLayoutParams().height))/density());
            refresh();
        }
        EditText offsetField(LinearLayout body,String name,float value){
            LinearLayout row=new LinearLayout(game);row.setGravity(Gravity.CENTER_VERTICAL);
            TextView title=new TextView(game);title.setText(tr(name));title.setTextSize(13);row.addView(title,new LinearLayout.LayoutParams(dp(110),-2));
            EditText field=new EditText(game);field.setSingleLine(true);field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_SIGNED|InputType.TYPE_NUMBER_FLAG_DECIMAL);
            field.setText(formatOffset(value));row.addView(field,new LinearLayout.LayoutParams(0,-2,1));body.addView(row);return field;
        }
        String formatOffset(float v){return String.format(java.util.Locale.ROOT,"%.1f",v);}
        float value(EditText f){float n=Float.parseFloat(f.getText().toString().trim());if(Float.isNaN(n)||Float.isInfinite(n)||Math.abs(n)>100000)throw new NumberFormatException();return n;}
        int w(){return snappedDimension(dp(Math.max(1,width.getProgress())),layer.getWidth());}
        int h(){return snappedDimension(dp(Math.max(1,height.getProgress())),layer.getHeight());}
        void refresh(){for(int i=0;i<8;i++){buttons[i].setSelected(i==selected);buttons[i].setAlpha(i==selected?1f:.65f);buttons[i].setText((i==selected?"✓ ":"")+ANCHOR_ICONS[i]+" "+tr(ANCHOR_NAMES[i]));}}
        void select(int a){
            if(a==selected)return;
            try{
                float x=anchorBaseX(selected,w())+value(offsetX)*density();
                float y=anchorBaseY(selected,h())+value(offsetY)*density();
                selected=a;
                offsetX.setText(formatOffset((x-anchorBaseX(a,w()))/density()));
                offsetY.setText(formatOffset((y-anchorBaseY(a,h()))/density()));
                refresh();
            }catch(NumberFormatException e){Toast.makeText(game,tr("Enter valid offsets first"),Toast.LENGTH_SHORT).show();}
        }
        boolean valid(){
            try{value(offsetX);value(offsetY);return true;}
            catch(NumberFormatException e){Toast.makeText(game,tr("Enter valid X and Y offsets"),Toast.LENGTH_SHORT).show();return false;}
        }
        void apply(View v){
            Position p=(Position)v.getTag();String k=anchorKey(p);
            float x=snapDp(value(offsetX)),y=snapDp(value(offsetY));
            int w=w(),h=h();
            v.getLayoutParams().width=w;v.getLayoutParams().height=h;v.requestLayout();
            // Do not use the old anchor when applying a newly selected anchor.
            v.setX(clamp(anchorBaseX(selected,w)+x*density(),0,layer.getWidth()-w));
            v.setY(clamp(anchorBaseY(selected,h)+y*density(),0,layer.getHeight()-h));
            prefs.edit().putInt(k+"point",selected).putFloat(k+"x",x).putFloat(k+"y",y)
                .putFloat(k+"w",storedDp(w)).putFloat(k+"h",storedDp(h))
                .putInt("size3_"+p.id+"w",w).putInt("size3_"+p.id+"h",h)
                .putFloat("pos2_"+p.id+"x",v.getX()/Math.max(1,layer.getWidth()-w))
                .putFloat("pos2_"+p.id+"y",v.getY()/Math.max(1,layer.getHeight()-h)).apply();
        }
    }
    private void coordinateDialog(View v) {
        Position p=(Position)v.getTag();
        LinearLayout body=column();
        Shortcut model=findShortcut(p.id);
        FunctionEditor fn=model==null||model.isJoystick()?null:new FunctionEditor(body,model);
        JoystickEditor joy=model!=null&&model.isJoystick()?new JoystickEditor(body,model):null;
        Button duplicate=null,front=null;
        if(model!=null){
            heading(body,"Control actions");
            LinearLayout actions=new LinearLayout(game);
            duplicate=new Button(game);duplicate.setAllCaps(false);duplicate.setText(tr("Duplicate"));
            front=new Button(game);front.setAllCaps(false);front.setText(tr("Bring to front"));
            actions.addView(duplicate,new LinearLayout.LayoutParams(0,-2,1));
            actions.addView(front,new LinearLayout.LayoutParams(0,-2,1));body.addView(actions);
        }
        AnchorEditor layoutEditor=new AnchorEditor(body,v);
        heading(body,"Button color & alpha (0–255)");
        int rgb=localButtonRgb(v);
        CheckBox rgbOverride=keyboardOption(body,"Override global button color",styleKey(v)+"rgbOverride",false);
        SeekBar red=slider(body,"R",255,Color.red(rgb)),green=slider(body,"G",255,Color.green(rgb)),blue=slider(body,"B",255,Color.blue(rgb));
        Runnable enableRgb=()->{boolean on=!useGlobalRgb()||rgbOverride.isChecked();red.setEnabled(on);green.setEnabled(on);blue.setEnabled(on);};
        rgbOverride.setOnCheckedChangeListener((box,on)->enableRgb.run());enableRgb.run();
        CheckBox override=new CheckBox(game);override.setText(tr("Override global button alpha"));override.setChecked(customAlpha(p));body.addView(override);
        SeekBar alpha=slider(body,"A",255,prefs.getInt("style4_"+p.id+"_a",255));
        alpha.setEnabled(override.isChecked());override.setOnCheckedChangeListener((box,checked)->alpha.setEnabled(checked));
        heading(body,"Shape & outline");
        int savedRound=prefs.getInt(styleKey(v)+"roundness",-1);
        int defaultRound=Math.round(200f*dp(5)/Math.max(1,Math.min(v.getLayoutParams().width,v.getLayoutParams().height)));
        CheckBox roundingOverride=new CheckBox(game);roundingOverride.setText(tr("Override global rounding"));
        roundingOverride.setChecked(prefs.getBoolean(styleKey(v)+"roundnessOverride",false));body.addView(roundingOverride);
        SeekBar rounding=slider(body,"Corner radius %",100,savedRound<0?defaultRound:savedRound);
        rounding.setEnabled(globalRounding()<0||roundingOverride.isChecked());
        roundingOverride.setOnCheckedChangeListener((b,c)->rounding.setEnabled(globalRounding()<0||c));
        CheckBox outlineStyleOverride=keyboardOption(body,"Override global outline style",styleKey(v)+"outlineStyleOverride",false);
        CheckBox border=new CheckBox(game);border.setText(tr("Enable outline"));border.setChecked(prefs.getBoolean(styleKey(v)+"outline",false));body.addView(border);
        int borderRgb=prefs.getInt(styleKey(v)+"outlineRgb",Color.WHITE);
        SeekBar or=slider(body,"Outline R",255,Color.red(borderRgb)),og=slider(body,"Outline G",255,Color.green(borderRgb)),ob=slider(body,"Outline B",255,Color.blue(borderRgb));
        CheckBox borderOverride=new CheckBox(game);borderOverride.setText(tr("Override global outline alpha"));borderOverride.setChecked(prefs.getBoolean(styleKey(v)+"outlineOverride",false));body.addView(borderOverride);
        SeekBar oa=slider(body,"Outline A",255,prefs.getInt(styleKey(v)+"outlineA",255));
        SeekBar ow=slider(body,"Outline width (dp)",12,prefs.getInt(styleKey(v)+"outlineWidth",2));
        Runnable enableBorder=()->{
            boolean local=!useGlobalOutline()||outlineStyleOverride.isChecked();
            boolean on=local?border.isChecked():globalOutlineEnabled();
            border.setEnabled(local);or.setEnabled(local&&on);og.setEnabled(local&&on);ob.setEnabled(local&&on);ow.setEnabled(local&&on);
            borderOverride.setEnabled(on);oa.setEnabled(on&&borderOverride.isChecked());
        };
        outlineStyleOverride.setOnCheckedChangeListener((b,c)->enableBorder.run());
        border.setOnCheckedChangeListener((b,c)->enableBorder.run());borderOverride.setOnCheckedChangeListener((b,c)->enableBorder.run());enableBorder.run();
        AlertDialog.Builder builder=new AlertDialog.Builder(game).setTitle(model!=null?actionCaption(model):v instanceof TextView?((TextView)v).getText():tr("Visibility button")).setView(scroll(body))
            .setPositiveButton(tr("Save"),null).setNegativeButton(tr("Cancel"),null);
        if(model!=null)builder.setNeutralButton(tr("Delete"),(d,i)->confirmDelete(model));
        AlertDialog dialog=builder.create();
        java.util.function.BooleanSupplier applyEdits=()->{
                if(!layoutEditor.valid())return false;
                if(fn!=null&&!fn.commit(model))return false;
                if(joy!=null&&!joy.commit(model))return false;
                layoutEditor.apply(v);
                prefs.edit().putInt("style4_"+p.id+"_rgb",Color.rgb(red.getProgress(),green.getProgress(),blue.getProgress()))
                    .putBoolean(styleKey(v)+"rgbOverride",rgbOverride.isChecked()).putBoolean(styleKey(v)+"outlineStyleOverride",outlineStyleOverride.isChecked())
                    .putBoolean("style4_"+p.id+"_override",override.isChecked()).putInt("style4_"+p.id+"_a",alpha.getProgress())
                    .putInt(styleKey(v)+"roundness",rounding.getProgress()).putBoolean(styleKey(v)+"roundnessOverride",roundingOverride.isChecked()).putBoolean(styleKey(v)+"outline",border.isChecked())
                    .putInt(styleKey(v)+"outlineRgb",Color.rgb(or.getProgress(),og.getProgress(),ob.getProgress()))
                    .putBoolean(styleKey(v)+"outlineOverride",borderOverride.isChecked()).putInt(styleKey(v)+"outlineA",oa.getProgress())
                    .putInt(styleKey(v)+"outlineWidth",Math.max(1,ow.getProgress())).apply();applyStyle(v);
                return true;
        };
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
            if(!applyEdits.getAsBoolean())return;
            if(model!=null){saveShortcuts();loadShortcuts();}dialog.dismiss();
        }));
        if(duplicate!=null)duplicate.setOnClickListener(b->{
            if(!applyEdits.getAsBoolean())return;
            if(duplicateControl(model,v))dialog.dismiss();
        });
        if(front!=null)front.setOnClickListener(b->{
            if(!applyEdits.getAsBoolean())return;
            shortcutModels.remove(model);shortcutModels.add(model);model.front=true;
            saveShortcuts();loadShortcuts();dialog.dismiss();
        });
        dialog.show();
    }
    // Edit gestures are routed before Android splits pointers among sibling views.
    // This lets a second finger begin just outside a small button without going to the PC.
    private float editLocalX(MotionEvent e,int i){
        int[] pos=new int[2];layer.getLocationOnScreen(pos);
        return e.getRawX()-e.getX(0)+e.getX(i)-pos[0];
    }
    private float editLocalY(MotionEvent e,int i){
        int[] pos=new int[2];layer.getLocationOnScreen(pos);
        return e.getRawY()-e.getY(0)+e.getY(i)-pos[1];
    }
    boolean ownsWideKey(float x,float y){
        if(!keyboard.split||keyboard.getVisibility()!=View.VISIBLE)return false;
        for(int i=layer.getChildCount()-1;i>=0;i--){
            View v=layer.getChildAt(i);
            if(v.getVisibility()!=View.VISIBLE||x<v.getX()||y<v.getY()||
                    x>=v.getX()+v.getWidth()||y>=v.getY()+v.getHeight())continue;
            if(v==keyboard)return !keyboard.inGap(x-v.getX(),y-v.getY());
            if(controls.contains(v)||v.isClickable())return false;
        }
        return false;
    }
    void deliverWideKeys(MotionEvent e){
        if(keyboard.getVisibility()!=View.VISIBLE)return;
        e.offsetLocation(-keyboard.getX(),-keyboard.getY());
        keyboard.onTouchEvent(e);
    }
    private View editHit(float x,float y){
        for(int i=layer.getChildCount()-1;i>=0;i--){
            View v=layer.getChildAt(i);
            if(v.getVisibility()!=View.VISIBLE||x<v.getX()||y<v.getY()||x>=v.getX()+v.getWidth()||y>=v.getY()+v.getHeight())continue;
            if(v==keyboard){if(keyboard.inGap(x-v.getX(),y-v.getY()))continue;return null;}
            if(controls.contains(v))return v;
        }
        return null;
    }
    private void editBaseline(MotionEvent e,int i){
        editX=editLocalX(e,i);editY=editLocalY(e,i);
        editOX=editTarget.getX();editOY=editTarget.getY();
        editW=editTarget.getLayoutParams().width;editH=editTarget.getLayoutParams().height;
    }
    private void beginPinch(MotionEvent e,int i,int j){
        editBaseline(e,i);
        float x=editLocalX(e,j),y=editLocalY(e,j);
        pinchDX=Math.abs(x-editX);pinchDY=Math.abs(y-editY);
        pinchCX=(x+editX)/2;pinchCY=(y+editY)/2;
        editPinch=true;editDragged=true;
    }
    private void pinchResize(MotionEvent e,int i,int j){
        float x1=editLocalX(e,i),y1=editLocalY(e,i),x2=editLocalX(e,j),y2=editLocalY(e,j);
        float dx=Math.abs(x2-x1),dy=Math.abs(y2-y1);
        float base=(float)Math.hypot(pinchDX,pinchDY);
        float uniform=(float)Math.hypot(dx,dy)/Math.max(dp(8),base);
        // Diagonal pinch controls both axes independently. For a nearly horizontal
        // or vertical start, use a uniform scale instead of unstable division.
        float sx=pinchDX>=dp(8)?dx/pinchDX:uniform;
        float sy=pinchDY>=dp(8)?dy/pinchDY:uniform;
        float w=clamp(editW*sx,Math.min(dp(20),layer.getWidth()),layer.getWidth());
        float h=clamp(editH*sy,Math.min(dp(20),layer.getHeight()),layer.getHeight());
        float cx=editOX+editW/2+(x1+x2)/2-pinchCX;
        float cy=editOY+editH/2+(y1+y2)/2-pinchCY;
        resizeControl(editTarget,w,h);move(editTarget,cx-editTarget.getLayoutParams().width/2f,cy-editTarget.getLayoutParams().height/2f);save(editTarget);
    }
    boolean handleEditTouch(MotionEvent e){
        int action=e.getActionMasked(),i=e.getActionIndex();
        if(action==MotionEvent.ACTION_DOWN){
            editTarget=null;
            if(!editing)return false;
            editTarget=editHit(editLocalX(e,0),editLocalY(e,0));
            if(editTarget==null)return false;
            editPointer=e.getPointerId(0);pinchPointer=-1;
            editDragged=editPinch=false;editStarted=e.getEventTime();
            editBaseline(e,0);
            editCorner=editX-editOX>editW-Math.min(dp(14),editW*.35f)&&editY-editOY>editH-Math.min(dp(14),editH*.35f);
            return true;
        }
        if(editTarget==null)return false;
        if(action==MotionEvent.ACTION_POINTER_DOWN&&pinchPointer<0){
            int first=e.findPointerIndex(editPointer);
            if(first>=0){pinchPointer=e.getPointerId(i);beginPinch(e,first,i);}
        }else if(action==MotionEvent.ACTION_MOVE){
            int first=e.findPointerIndex(editPointer),second=e.findPointerIndex(pinchPointer);
            if(first>=0&&second>=0&&editPinch)pinchResize(e,first,second);
            else if(first>=0){
                float dx=editLocalX(e,first)-editX,dy=editLocalY(e,first)-editY;
                if(Math.abs(dx)+Math.abs(dy)>dp(4))editDragged=true;
                if(editDragged){
                    if(editCorner)resizeControl(editTarget,Math.min(editW+dx,layer.getWidth()-editOX),Math.min(editH+dy,layer.getHeight()-editOY));
                    else move(editTarget,editOX+dx,editOY+dy);
                }
            }
        }else if(action==MotionEvent.ACTION_POINTER_UP){
            int id=e.getPointerId(i);
            if(id==editPointer||id==pinchPointer){
                int keep=id==editPointer?pinchPointer:editPointer;
                int k=e.findPointerIndex(keep);
                editPointer=keep;pinchPointer=-1;editPinch=false;editCorner=false;
                if(k>=0)editBaseline(e,k);
            }
        }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            View target=editTarget;editTarget=null;editPointer=pinchPointer=-1;
            if(editDragged)save(target);
            else if(action==MotionEvent.ACTION_UP){
                if(target==editButton&&e.getEventTime()-editStarted<500)setEditing(false);
                else coordinateDialog(target);
            }
        }
        return true;
    }
    private void bindControl(View v,Runnable action,int[] keys) {
        Shortcut model=findShortcut(((Position)v.getTag()).id);
        v.setOnTouchListener(new View.OnTouchListener(){
            float x,y,ox,oy,ow,oh;boolean moving,dragged,pressed,resizingControl;int pointer=-1;long started;
            public boolean onTouch(View view,MotionEvent e){
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        pointer=e.getPointerId(0);x=e.getRawX();y=e.getRawY();ox=view.getX();oy=view.getY();
                        moving=editing;dragged=false;pressed=!moving&&keys!=null;started=e.getEventTime();
                        ow=view.getLayoutParams().width;oh=view.getLayoutParams().height;
                        resizingControl=moving&&e.getX(0)>ow-Math.min(dp(14),ow*.35f)&&e.getY(0)>oh-Math.min(dp(14),oh*.35f);
                        if(pressed&&model!=null&&model.toggle){
                            pressed=false;
                            if(toggledShortcuts.remove(model.id)){
                                for(int i=keys.length-1;i>=0;i--)up(keys[i]);view.setActivated(false);
                            }else{
                                toggledShortcuts.add(model.id);for(int k:keys)down(k);view.setActivated(true);
                            }
                            view.invalidate();
                        }else if(pressed)for(int k:keys)down(k);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if(moving){int i=e.findPointerIndex(pointer);if(i<0)return true;
                            float dx=e.getRawX()-e.getX(0)+e.getX(i)-x,dy=e.getRawY()-e.getY(0)+e.getY(i)-y;
                            if(Math.abs(dx)+Math.abs(dy)>dp(4))dragged=true;
                            if(dragged){if(resizingControl)resizeControl(view,Math.min(ow+dx,layer.getWidth()-ox),Math.min(oh+dy,layer.getHeight()-oy));else move(view,ox+dx,oy+dy);}}
                        return true;
                    case MotionEvent.ACTION_POINTER_UP:
                        if(e.getPointerId(e.getActionIndex())!=pointer)return true;
                    case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:
                        if(pointer<0)return true;pointer=-1;
                        if(pressed){for(int i=keys.length-1;i>=0;i--)up(keys[i]);pressed=false;}
                        else if(moving){
                            if(dragged)save(view);
                            else if(e.getActionMasked()!=MotionEvent.ACTION_CANCEL){
                                if(view==editButton&&e.getEventTime()-started<500)setEditing(false);else coordinateDialog(view);
                            }
                        }else if(action!=null&&e.getActionMasked()!=MotionEvent.ACTION_CANCEL)action.run();
                        moving=false;return true;
                    default:return true;
                }
            }
        });
    }
    private void setEditing(boolean value) {
        release.run();editing=value;editButton.setText(editing?"✓":"✥");
        editFrame.setVisibility(editing?View.VISIBLE:View.GONE);if(editing)editFrame.bringToFront();
        applyStyle(editButton);
        for(View v:shortcuts)if(v instanceof Joystick)v.invalidate();
        if(editing)Toast.makeText(game,tr("Drag to move; pinch or drag lower-right to resize; tap to edit. Hold ✓ to edit it."),Toast.LENGTH_SHORT).show();
    }
    private void refreshVisibility(){
        if(visibilityButtons.isEmpty())hidden=false;
        for(View v:controls)v.setVisibility(!hidden||visibilityButtons.contains(v)?View.VISIBLE:View.GONE);
        keyboard.setVisibility(!hidden&&keyboardOpen?View.VISIBLE:View.GONE);
        for(View v:visibilityButtons){v.invalidate();v.bringToFront();}
    }
    private void toggleHidden() {
        release.run();hidden=!hidden;refreshVisibility();
    }
    void toggleKeyboard() {
        release.run();
        if(hidden){hidden=false;refreshVisibility();}
        keyboardOpen=!keyboardOpen;keyboard.setVisibility(keyboardOpen?View.VISIBLE:View.GONE);
        if(keyboardOpen){keyboard.restore();keyboard.bringToFront();keyboardButton.bringToFront();for(View v:visibilityButtons)v.bringToFront();}
        if(editing)editFrame.bringToFront();
    }
    private void toggleLocalLanguage(){keyboard.finishComposition();keyboard.invalidateCorrection();korean=!korean;keyboard.layoutKeys();keyboard.invalidate();}
    void invalidateGlideCorrection(){keyboard.finishComposition();keyboard.invalidateCorrection();}
    void observeGlideTouch(MotionEvent e){
        if(e.getActionMasked()!=MotionEvent.ACTION_DOWN&&e.getActionMasked()!=MotionEvent.ACTION_POINTER_DOWN)return;
        int[] loc=new int[2];keyboard.getLocationOnScreen(loc);int i=e.getActionIndex();
        float x=e.getRawX()-e.getX(0)+e.getX(i)-loc[0],y=e.getRawY()-e.getY(0)+e.getY(i)-loc[1];
        if(!keyboardOpen||hidden||!keyboard.isCandidatePoint(x,y))keyboard.invalidateCorrection();
        if(!keyboardOpen||hidden||x<0||y<0||x>=keyboard.getWidth()||y>=keyboard.getHeight())keyboard.finishComposition();
    }
    private static boolean localAction(String s){return s.equalsIgnoreCase("Keyboard")||s.equals(LOCAL_LANGUAGE_ACTION)||s.equals(VISIBILITY_ACTION);}
    private static final String[] MODIFIER_KEYS={"Ctrl","RCtrl","Shift","RShift","Alt","RAlt","Win","RWin","Esc","Tab","Caps","Enter","Space","Back","Delete","Left","Up","Down","Right","Home","End","Page_up","Page_down","Insert","Menu","Num Lock","Scroll Lock","Print Screen","Pause","Clear"};
    private static final String[] FUNCTION_KEYS={"F1","F2","F3","F4","F5","F6","F7","F8","F9","F10","F11","F12","F13","F14","F15","F16","F17","F18","F19","F20","F21","F22","F23","F24"};
    private static final String[] NUMPAD_KEYS={"Numpad 0","Numpad 1","Numpad 2","Numpad 3","Numpad 4","Numpad 5","Numpad 6","Numpad 7","Numpad 8","Numpad 9","Numpad Divide","Numpad Multiply","Numpad Subtract","Numpad Add","Numpad Dot"};
    private static final String[] SYMBOL_KEYS={"-","=","[","]","\\",";","'",",",".","/","\u0060"};
    private static final String[] WHEEL_KEYS={"Scroll Up","Scroll Down","Scroll Left","Scroll Right"};
    private static final String[] XBOX_KEYS={"Xbox A","Xbox B","Xbox X","Xbox Y","Xbox LB","Xbox RB","Xbox Up","Xbox Left","Xbox Down","Xbox Right","Xbox Start","Xbox Back","Xbox L3","Xbox R3","Xbox Guide","Xbox LT","Xbox RT"};
    private static int key(String s) {
        if(s.matches("F(1[3-9]|2[0-4])"))return 1000+Integer.parseInt(s.substring(1));
        for(int i=0;i<XBOX_KEYS.length;i++)if(XBOX_KEYS[i].equalsIgnoreCase(s))return -101-i;
        switch(s.toUpperCase(java.util.Locale.ROOT)) {
            case "MOUSELEFT":case "LMB":case "MOUSE1":return -11;
            case "MOUSEMIDDLE":case "MMB":case "MOUSE3":return -12;
            case "MOUSERIGHT":case "RMB":case "MOUSE2":return -13;
            case "MOUSE4":case "X1":return -14;
            case "MOUSE5":case "X2":return -15;
            case "<-":case "←BK":return KeyEvent.KEYCODE_DEL;
            case "ESC":return KeyEvent.KEYCODE_ESCAPE;
            case "BACK":case "DEL":return KeyEvent.KEYCODE_DEL;
            case "DELETE":return KeyEvent.KEYCODE_FORWARD_DEL;
            case "CTRL":case "LCTRL":return KeyEvent.KEYCODE_CTRL_LEFT;
            case "RCTRL":return KeyEvent.KEYCODE_CTRL_RIGHT;
            case "SHIFT":case "LSHIFT":return KeyEvent.KEYCODE_SHIFT_LEFT;
            case "RSHIFT":return KeyEvent.KEYCODE_SHIFT_RIGHT;
            case "ALT":case "LALT":return KeyEvent.KEYCODE_ALT_LEFT;
            case "RALT":return KeyEvent.KEYCODE_ALT_RIGHT;
            case "WIN":case "LWIN":return KeyEvent.KEYCODE_META_LEFT;
            case "RWIN":return KeyEvent.KEYCODE_META_RIGHT;
            case "SCROLL UP":case "WHEEL UP":return WHEEL_UP;
            case "SCROLL DOWN":case "WHEEL DOWN":return WHEEL_DOWN;
            case "SCROLL LEFT":case "WHEEL LEFT":return WHEEL_LEFT;
            case "SCROLL RIGHT":case "WHEEL RIGHT":return WHEEL_RIGHT;
            case "PRINT SCREEN":return KeyEvent.KEYCODE_SYSRQ;
            case "PAUSE":return KeyEvent.KEYCODE_BREAK;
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
            case "\\":return KeyEvent.KEYCODE_BACKSLASH;
            case "\u0060":return KeyEvent.KEYCODE_GRAVE;
            default:return KeyEvent.keyCodeFromString("KEYCODE_"+s.toUpperCase(java.util.Locale.ROOT).replace(' ','_'));
        }
    }
    private static boolean templateAction(String s){return s.startsWith("Template:")&&s.length()>9;}
    private boolean validAction(String s){return localAction(s)||templateAction(s)||parse(s)!=null;}
    private int[] parse(String s) {
        String[] parts=s.split("\\+");int[] result=new int[parts.length];
        for(int i=0;i<parts.length;i++){result[i]=key(parts[i].trim());if(result[i]==0)return null;}return result;
    }
    private static final class Shortcut {
        final String id;
        String function, label;
        String type="button";
        String[] directions={"W","A","S","D"}; // up, left, down, right
        boolean centerEnabled, zone, toggle, front;
        int zoneStickSize=120;
        String center="LMB";
        int speed=600, wheelSpeed=600, deadzone=10;
        boolean isJoystick(){return !type.equals("button");}
        Shortcut(String id,String function,String label){this.id=id;this.function=function;this.label=label;}
        String caption(){return label.isEmpty()?(isJoystick()?(zone?"Joystick zone":type.equals("round")?"Round joystick":"D-pad"):function):label;}
    }
    private Shortcut findShortcut(String id){
        for(Shortcut m:shortcutModels)if(m.id.equals(id))return m;return null;
    }
    // Migrate the old fixed eye to a normal, editable shortcut once per template.
    // The marker is exported so an intentionally deleted button never reappears.
    private void migrateVisibility(){
        if(prefs.getBoolean(VISIBILITY_MIGRATED,false))return;
        boolean exists=false;
        for(Shortcut m:shortcutModels)if(m.function.equals(VISIBILITY_ACTION)||m.id.equals("eye"))exists=true;
        if(!exists)shortcutModels.add(new Shortcut("eye",VISIBILITY_ACTION,""));
        prefs.edit().putBoolean(VISIBILITY_MIGRATED,true).putBoolean("style4_eye_override",false).apply();
        saveShortcuts();
    }
    private void readShortcuts(){
        shortcutModels.clear();
        String saved=prefs.getString("shortcutModels5",null);
        if(saved!=null){
            try{
                JSONArray rows=new JSONArray(saved);
                for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);
                    String f=row.getString("function");
                    String type=row.optString("type","button");
                    if(type.equals("round")||type.equals("cross")){
                        Shortcut m=new Shortcut(row.getString("id"),f,row.optString("label",""));m.type=type;
                        JSONArray dirs=row.optJSONArray("directions");
                        if(dirs!=null)for(int j=0;j<4;j++)m.directions[j]=dirs.optString(j,m.directions[j]);
                        m.centerEnabled=row.optBoolean("centerEnabled",false);m.center=row.optString("center","LMB");
                        m.zone=row.optBoolean("zone",false);m.zoneStickSize=Math.max(30,Math.min(400,row.optInt("zoneStickSize",120)));
                        m.speed=Math.max(1,Math.min(3000,row.optInt("speed",600)));
                        m.wheelSpeed=Math.max(1,Math.min(2400,row.optInt("wheelSpeed",600)));
                        int defaultDeadzone=type.equals("cross")?3:10;
                        m.deadzone=Math.max(0,Math.min(90,row.optInt("deadzone",defaultDeadzone)));
                        // Only migrate the old shared default; preserve other existing values.
                        if(type.equals("cross")&&!row.optBoolean("deadzone12",false)&&m.deadzone==10)m.deadzone=3;
                        m.front=row.optBoolean("front",false);shortcutModels.add(m);
                    }else if(validAction(f)){
                        Shortcut m=new Shortcut(row.getString("id"),f,row.optString("label",""));
                        m.toggle=row.optBoolean("toggle",false)&&!localAction(f)&&!templateAction(f);
                        m.front=row.optBoolean("front",false);shortcutModels.add(m);
                    }
                }
                migrateVisibility();return;
            }catch(JSONException e){shortcutModels.clear();}
        }
        int i=0;
        for(String token:prefs.getString("shortcuts","Esc;Ctrl+C;Ctrl+V;Alt+Tab").split(";")){
            String f=token.trim();
            if(validAction(f))shortcutModels.add(new Shortcut("shortcut"+(i++),f,""));
        }
        migrateVisibility();saveShortcuts();
    }
    private void saveShortcuts(){
        JSONArray rows=new JSONArray();
        for(Shortcut m:shortcutModels){
            JSONObject row=new JSONObject();
            try{row.put("id",m.id);row.put("function",m.function);row.put("label",m.label);row.put("type",m.type);
                if(m.front)row.put("front",true);
                if(!m.isJoystick()&&m.toggle)row.put("toggle",true);
                if(m.isJoystick()){
                    JSONArray dirs=new JSONArray();for(String dir:m.directions)dirs.put(dir);
                    row.put("directions",dirs);row.put("centerEnabled",m.centerEnabled);row.put("center",m.center);
                    row.put("zone",m.zone);row.put("zoneStickSize",m.zoneStickSize);
                    row.put("speed",m.speed);row.put("wheelSpeed",m.wheelSpeed);row.put("deadzone",m.deadzone);row.put("deadzone12",true);
                }
                rows.put(row);}
            catch(JSONException e){throw new IllegalStateException(e);}
        }
        prefs.edit().putString("shortcutModels5",rows.toString()).apply();
    }
    private void loadShortcuts() {
        releaseAll();
        for(View v:shortcuts){if(v instanceof Joystick)((Joystick)v).dispose();layer.removeView(v);controls.remove(v);}shortcuts.clear();visibilityButtons.clear();
        int i=0;
        for(Shortcut model:shortcutModels){
            if(model.isJoystick()){
                Joystick v=new Joystick(model);
                addControl(v,model.id,model.zone?220:120,model.zone?180:120,model.type.equals("round")?.12f:.75f,.75f,null,null,true);
                v.setOnTouchListener(null);
                v.attachIndicator();
                if(hidden)v.setVisibility(View.GONE);
                shortcuts.add(v);i++;continue;
            }
            boolean isKeyboard=model.function.equalsIgnoreCase("Keyboard");
            boolean isLocalLanguage=model.function.equals(LOCAL_LANGUAGE_ACTION);
            boolean isVisibility=model.function.equals(VISIBILITY_ACTION);
            boolean isTemplate=templateAction(model.function);
            int[] keys=isKeyboard||isLocalLanguage||isTemplate||isVisibility?null:parse(model.function);
            if(!isKeyboard&&!isLocalLanguage&&!isTemplate&&!isVisibility&&keys==null)continue;
            TextView v=isVisibility&&model.label.isEmpty()?new VisibilityButton():button(isTemplate&&model.label.isEmpty()?templateName(model.function.substring(9)):model.caption());
            int size=prefs.getInt("shortcutSize",52);
            v.setContentDescription(tr(model.function));
            boolean legacyEye=model.id.equals("eye");
            addControl(v,model.id,legacyEye?36:size,legacyEye?36:38,0,legacyEye?1:Math.min(.85f,.12f+i*.13f),
                isKeyboard?this::toggleKeyboard:isLocalLanguage?this::toggleLocalLanguage:isVisibility?this::toggleHidden:isTemplate?()->switchTemplate(model.function.substring(9),false):null,keys,true);
            if(isVisibility)visibilityButtons.add(v);
            shortcuts.add(v);i++;
        }
        // Zones receive background touches by default; an explicit front action overrides that.
        for(View v:controls)if(!(v instanceof Joystick)||!((Joystick)v).model.zone||((Joystick)v).model.front)v.bringToFront();
        if(keyboardOpen)keyboard.bringToFront();
        keyboardButton.bringToFront();refreshVisibility();
        if(editing)editFrame.bringToFront();
    }
    private final class VisibilityButton extends TextView{
        VisibilityButton(){super(game);setGravity(Gravity.CENTER);setFocusable(false);}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            float w=getWidth(),h=getHeight(),cx=w/2,cy=h/2;
            Paint p=controlPaint;p.setColor(globalTextColor(this));p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1.8f));
            Path path=new Path();path.moveTo(w*.18f,cy);path.quadTo(cx,h*.13f,w*.82f,cy);
            path.quadTo(cx,h*.87f,w*.18f,cy);path.close();c.drawPath(path,p);
            c.drawCircle(cx,cy,Math.min(w,h)*.12f,p);
            if(hidden)c.drawLine(w*.2f,h*.2f,w*.8f,h*.8f,p);
            p.setStyle(Paint.Style.FILL);
        }
    }
    private boolean duplicateControl(Shortcut source,View view){
        if(shortcutModels.size()>=500){Toast.makeText(game,tr("Maximum 500 controls"),Toast.LENGTH_SHORT).show();return false;}
        String id=(source.isJoystick()?"joystick_":"shortcut_")+UUID.randomUUID();
        Shortcut copy=new Shortcut(id,source.function,source.label);
        copy.type=source.type;copy.directions=source.directions.clone();copy.centerEnabled=source.centerEnabled;copy.center=source.center;
        copy.zone=source.zone;copy.zoneStickSize=source.zoneStickSize;copy.speed=source.speed;copy.wheelSpeed=source.wheelSpeed;
        copy.deadzone=source.deadzone;copy.toggle=source.toggle;copy.front=source.front;
        SharedPreferences.Editor ed=prefs.edit();
        for(java.util.Map.Entry<String,?> entry:prefs.getAll().entrySet()){
            String k=entry.getKey();
            if(!(k.equals("pos2_"+source.id+"x")||k.equals("pos2_"+source.id+"y")||k.equals("size3_"+source.id+"w")||k.equals("size3_"+source.id+"h")||k.startsWith("style4_"+source.id+"_")||k.startsWith("anchor11_"+source.id+"_")))continue;
            String dest=k.replace(source.id,id);Object value=entry.getValue();
            if(value instanceof Boolean)ed.putBoolean(dest,(Boolean)value);
            else if(value instanceof Integer)ed.putInt(dest,(Integer)value);
            else if(value instanceof Float)ed.putFloat(dest,(Float)value);
            else if(value instanceof String)ed.putString(dest,(String)value);
        }
        int w=view.getLayoutParams().width,h=view.getLayoutParams().height,a=anchorOf(view);
        float maxX=Math.max(0,layer.getWidth()-w),maxY=Math.max(0,layer.getHeight()-h);
        float shift=dp(Math.max(14,snapUnit()));
        float x=snapPosition(view.getX()+(view.getX()+shift<=maxX?shift:-shift),anchorBaseX(a,w),maxX);
        float y=snapPosition(view.getY()+(view.getY()+shift<=maxY?shift:-shift),anchorBaseY(a,h),maxY);
        String k="anchor11_"+id+"_";
        ed.putInt(k+"point",a).putFloat(k+"x",storedDp(x-anchorBaseX(a,w))).putFloat(k+"y",storedDp(y-anchorBaseY(a,h)))
          .putFloat(k+"w",w/density()).putFloat(k+"h",h/density()).putInt("size3_"+id+"w",w).putInt("size3_"+id+"h",h)
          .putFloat("pos2_"+id+"x",x/Math.max(1,maxX)).putFloat("pos2_"+id+"y",y/Math.max(1,maxY)).apply();
        shortcutModels.add(copy);saveShortcuts();loadShortcuts();return true;
    }
    private void confirmDelete(Shortcut m){
        new AlertDialog.Builder(game).setTitle(tr("Delete "+actionCaption(m)+"?")).setMessage(tr("Only this shortcut will be removed."))
            .setPositiveButton(tr("Delete"),(d,i)->{
                release.run();shortcutModels.remove(m);saveShortcuts();
                SharedPreferences.Editor ed=prefs.edit();
                for(String k:prefs.getAll().keySet())if(k.equals("pos2_"+m.id+"x")||k.equals("pos2_"+m.id+"y")||k.equals("size3_"+m.id+"w")||k.equals("size3_"+m.id+"h")||k.startsWith("style4_"+m.id+"_")||k.startsWith("anchor11_"+m.id+"_"))ed.remove(k);
                ed.apply();loadShortcuts();
            }).setNegativeButton(tr("Cancel"),null).show();
    }
    private final class FunctionEditor {
        final ArrayList<String> parts=new ArrayList<>();
        final EditText label;
        final TextView current;
        final CheckBox toggle;
        FunctionEditor(LinearLayout body,Shortcut model){
            heading(body,"Key mapping");
            for(String part:model.function.split("\\+"))if(!part.isEmpty())parts.add(part);
            label=new EditText(game);label.setSingleLine(true);label.setHint(tr("Button label (optional)"));label.setText(model.label);body.addView(label);
            current=new TextView(game);current.setPadding(0,dp(5),0,dp(5));body.addView(current);
            LinearLayout buttons=new LinearLayout(game);
            Button add=new Button(game);add.setText(tr("Add input"));buttons.addView(add,new LinearLayout.LayoutParams(0,-2,1));
            Button remove=new Button(game);remove.setText(tr("Remove last input"));buttons.addView(remove,new LinearLayout.LayoutParams(0,-2,1));
            body.addView(buttons);
            toggle=new CheckBox(game);toggle.setText(tr("Toggle Key"));toggle.setChecked(model.toggle);body.addView(toggle);
            add.setOnClickListener(v->chooseCategory());
            remove.setOnClickListener(v->{if(!parts.isEmpty())parts.remove(parts.size()-1);refresh();});
            refresh();
        }
        void refresh(){
            current.setText(parts.isEmpty()?tr("No keys assigned"):parts.size()==1&&templateAction(parts.get(0))?tr("Template: ")+templateName(parts.get(0).substring(9)):android.text.TextUtils.join(" + ",tr(parts.toArray(new String[0]))));
            boolean allowed=!parts.isEmpty();
            for(String k:parts)if(localAction(k)||templateAction(k)){allowed=false;break;}
            toggle.setEnabled(allowed);
        }
        void chooseCategory(){
            String[] groups={"Letters & numbers","Modifiers & navigation","Function keys","Mouse buttons","Symbols","Overlay actions","Xbox buttons","Change Template","Numpad","Mouse wheel"};
            new AlertDialog.Builder(game).setTitle(tr("Add input")).setItems(tr(groups),(d,i)->{
                if(i==7){pickTemplate("Change Template",id->{parts.clear();parts.add("Template:"+id);refresh();});return;}
                String[] keys;
                switch(i){
                    case 0:keys="A B C D E F G H I J K L M N O P Q R S T U V W X Y Z 0 1 2 3 4 5 6 7 8 9".split(" ");break;
                    case 1:keys=MODIFIER_KEYS;break;
                    case 2:keys=FUNCTION_KEYS;break;
                    case 3:keys=new String[]{"LMB","RMB","MMB","Mouse4","Mouse5"};break;
                    case 4:keys=SYMBOL_KEYS;break;
                    case 5:keys=new String[]{"Keyboard",LOCAL_LANGUAGE_ACTION,VISIBILITY_ACTION};break;
                    case 8:keys=NUMPAD_KEYS;break;
                    case 9:keys=WHEEL_KEYS;break;
                    default:keys=XBOX_KEYS;break;
                }
                new AlertDialog.Builder(game).setTitle(tr(groups[i])).setItems(tr(keys),(a,b)->{
                    String k=keys[b];
                    if(localAction(k)){parts.clear();parts.add(k);}
                    else{parts.removeIf(RemoteInputOverlay::localAction);parts.removeIf(RemoteInputOverlay::templateAction);if(!parts.contains(k))parts.add(k);}
                    refresh();
                }).setNegativeButton(tr("Cancel"),null).show();
            }).setNegativeButton(tr("Cancel"),null).show();
        }
        boolean commit(Shortcut model){
            String f=android.text.TextUtils.join("+",parts);
            if(f.isEmpty()||!validAction(f)){
                Toast.makeText(game,tr("Select a valid key mapping"),Toast.LENGTH_SHORT).show();return false;
            }
            model.function=f;model.label=label.getText().toString().trim();model.toggle=toggle.isEnabled()&&toggle.isChecked();return true;
        }
    }
    private void addShortcut(){
        Shortcut model=new Shortcut("shortcut_"+UUID.randomUUID(),"","");
        LinearLayout body=column();FunctionEditor editor=new FunctionEditor(body,model);
        AlertDialog dialog=new AlertDialog.Builder(game).setTitle(tr("Add Button")).setView(body)
            .setPositiveButton(tr("Add"),null).setNegativeButton(tr("Cancel"),null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
            if(!editor.commit(model))return;
            shortcutModels.add(model);saveShortcuts();loadShortcuts();dialog.dismiss();
        }));dialog.show();
    }
    private static final String TEMPLATE_STORE="templateLibrary10",ACTIVE_TEMPLATE="activeTemplate10";
    private final ArrayList<JSONObject> templates=new ArrayList<>();
    private String activeTemplate;
    private boolean templatePref(String k){
        return k.equals(VISIBILITY_MIGRATED)||k.equals("shortcutModels5")||k.equals("shortcuts")||k.equals("shortcutSize")||k.equals("shortcutAlpha")||
            k.equals("globalOutlineAlpha9")||k.equals("volumeMouse")||k.equals("koreanWinSpace")||
            k.equals(TEXT_RGB)||k.equals(TEXT_ALPHA)||k.equals(TEXT_SIZE)||k.equals(TEXT_BOLD)||k.equals(GLOBAL_ROUNDING)||k.equals(TEXT_IGNORE_ALPHA)||
            k.equals(GLOBAL_RGB)||k.equals(GLOBAL_USE_RGB)||k.equals(GLOBAL_USE_OUTLINE)||k.equals(GLOBAL_OUTLINE_ENABLED)||k.equals(GLOBAL_OUTLINE_RGB)||k.equals(GLOBAL_OUTLINE_WIDTH)||k.equals(SNAP_UNIT)||
            k.startsWith("pos2_")||k.startsWith("size3_")||k.startsWith("style4_")||k.startsWith("kb2_")||k.startsWith("kb4_")||k.startsWith("kb13_")||k.startsWith("anchor11_");
    }
    private JSONObject snapshot(String id,String name){
        JSONObject settings=new JSONObject(),out=new JSONObject();
        try{
            for(java.util.Map.Entry<String,?> e:prefs.getAll().entrySet())if(templatePref(e.getKey()))settings.put(e.getKey(),e.getValue());
            out.put("format","MoonlightRemoteTemplate");out.put("version",1);out.put("id",id);out.put("name",name);out.put("settings",settings);
        }catch(JSONException e){throw new IllegalStateException(e);}
        return out;
    }
    private JSONObject findTemplate(String id){for(JSONObject t:templates)if(t.optString("id").equals(id))return t;return null;}
    private String templateName(String id){JSONObject t=findTemplate(id);return t==null?"Missing template":t.optString("name");}
    private void persistTemplates(){
        JSONArray arr=new JSONArray();for(JSONObject t:templates)arr.put(t);
        prefs.edit().putString(TEMPLATE_STORE,arr.toString()).putString(ACTIVE_TEMPLATE,activeTemplate).apply();
    }
    private void saveActiveTemplate(){
        JSONObject old=findTemplate(activeTemplate);
        if(old!=null)templates.set(templates.indexOf(old),snapshot(activeTemplate,old.optString("name")));
        persistTemplates();
    }
    private JSONObject defaultXboxTemplate() throws JSONException {
        JSONObject out=snapshot("default-xbox","Xbox");JSONObject settings=new JSONObject();out.put("settings",settings);
        JSONArray rows=new JSONArray();
        String[][] dirs={{"Xbox LS Up","Xbox LS Left","Xbox LS Down","Xbox LS Right"},{"Xbox RS Up","Xbox RS Left","Xbox RS Down","Xbox RS Right"}};
        for(int i=0;i<2;i++){
            String id="default_stick_"+i;JSONObject row=new JSONObject();row.put("id",id);row.put("function","");row.put("type","round");
            row.put("label",i==0?"LS":"RS");row.put("centerEnabled",true);row.put("center",i==0?"Xbox L3":"Xbox R3");
            JSONArray map=new JSONArray();for(String d:dirs[i])map.put(d);row.put("directions",map);rows.put(row);
            settings.put("pos2_"+id+"x",i==0?.08:.92);settings.put("pos2_"+id+"y",.78);
        }
        String[] buttons={"Xbox A","Xbox B","Xbox X","Xbox Y","Xbox LB","Xbox RB","Xbox LT","Xbox RT","Xbox Start","Xbox Back","Template:default-desktop"};
        float[][] positions={{.88f,.48f},{.97f,.35f},{.79f,.35f},{.88f,.22f},{.08f,.05f},{.9f,.05f},{.08f,.2f},{.9f,.17f},{.57f,.05f},{.43f,.05f},{.5f,.9f}};
        for(int i=0;i<buttons.length;i++){
            String id="default_pad_"+i;JSONObject row=new JSONObject();row.put("id",id);row.put("type","button");row.put("function",buttons[i]);
            row.put("label",i==10?"Desktop":buttons[i].substring(5));rows.put(row);
            settings.put("pos2_"+id+"x",positions[i][0]);settings.put("pos2_"+id+"y",positions[i][1]);
        }
        settings.put("shortcutModels5",rows.toString());settings.put("shortcutAlpha",.85);settings.put("volumeMouse",false);return out;
    }
    private JSONObject bundledTemplate(String id) throws JSONException {
        try(java.io.InputStream in=game.getAssets().open("remote_templates/"+id+".json");
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
            byte[] buffer=new byte[4096];int n;
            while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
            return validateTemplate(new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8));
        }catch(java.io.IOException e){throw new JSONException("Missing bundled template: "+id);}
    }
    private boolean builtInTemplate(String id){return "default-desktop".equals(id)||"default-xbox".equals(id);}
    private void normalizePresetEdit(JSONObject settings) throws JSONException {
        settings.put("anchor11_edit_point",1);settings.put("anchor11_edit_w",59);settings.put("anchor11_edit_h",43);
        settings.put("anchor11_edit_x",-30);settings.put("anchor11_edit_y",18);
        settings.put("size3_editw",dp(59));settings.put("size3_edith",dp(43));
    }
    private void writeTemplatePrefs(JSONObject settings,SharedPreferences.Editor ed){
        for(String k:prefs.getAll().keySet())if(templatePref(k))ed.remove(k);
        java.util.Iterator<String> keys=settings.keys();
        while(keys.hasNext()){
            String k=keys.next();if(!templatePref(k))continue;Object val=settings.opt(k);
            if(val instanceof Boolean)ed.putBoolean(k,(Boolean)val);
            else if(val instanceof String)ed.putString(k,(String)val);
            else if(val instanceof Number){
                if(k.startsWith("pos2_")||k.startsWith("kb2_")||k.equals("shortcutAlpha")||(k.startsWith("anchor11_")&&!k.endsWith("_point")))ed.putFloat(k,((Number)val).floatValue());
                else ed.putInt(k,((Number)val).intValue());
            }
        }
    }
    // Fix only the supplied Xbox preset D-pad if it still has the old WASD mapping.
    private String migrateXboxDpad(String raw) throws JSONException {
        if(raw==null)return null;
        JSONArray rows=new JSONArray(raw);
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);
            if(!"joystick_736ec84b-0841-4f13-9db0-89481243f3c2".equals(row.optString("id"))||!"cross".equals(row.optString("type")))continue;
            JSONArray dirs=row.optJSONArray("directions");
            if(dirs!=null&&dirs.length()==4&&"W".equals(dirs.optString(0))&&"A".equals(dirs.optString(1))&&"S".equals(dirs.optString(2))&&"D".equals(dirs.optString(3))){
                row.put("directions",new JSONArray(java.util.Arrays.asList("Xbox Up","Xbox Left","Xbox Down","Xbox Right")));
                return rows.toString();
            }
        }
        return raw;
    }
    private void initTemplates(){
        activeTemplate=prefs.getString(ACTIVE_TEMPLATE,"default-desktop");
        try{
            JSONArray arr=new JSONArray(prefs.getString(TEMPLATE_STORE,"[]"));
            for(int i=0;i<arr.length();i++){JSONObject t=arr.getJSONObject(i);if(!t.optString("id").isEmpty()&&t.optJSONObject("settings")!=null)templates.add(t);}
        }catch(JSONException e){templates.clear();}
        if(templates.isEmpty()){
            boolean hasLegacy=false;
            for(String k:prefs.getAll().keySet())if(templatePref(k)){hasLegacy=true;break;}
            activeTemplate="default-desktop";
            try{
                JSONObject desktop=bundledTemplate("default-desktop"),xbox=bundledTemplate("default-xbox");
                if(hasLegacy)desktop=snapshot(activeTemplate,"Desktop");
                templates.add(desktop);templates.add(xbox);
                if(!hasLegacy){SharedPreferences.Editor ed=prefs.edit();writeTemplatePrefs(desktop.getJSONObject("settings"),ed);ed.apply();}
            }catch(JSONException e){
                templates.clear();templates.add(snapshot(activeTemplate,"Desktop"));
                try{templates.add(defaultXboxTemplate());}catch(JSONException ex){throw new IllegalStateException(ex);}
            }
        }else if(findTemplate(activeTemplate)==null){activeTemplate=templates.get(0).optString("id");}
        // Upgrade built-in layouts once without replacing users' saved mappings.
        if(!prefs.getBoolean("presetEditNormalized15",false)){
            try{
                for(JSONObject t:templates)if(builtInTemplate(t.optString("id")))normalizePresetEdit(t.getJSONObject("settings"));
                SharedPreferences.Editor ed=prefs.edit();
                if(builtInTemplate(activeTemplate)){
                    ed.putInt("anchor11_edit_point",1).putFloat("anchor11_edit_w",59f).putFloat("anchor11_edit_h",43f)
                        .putFloat("anchor11_edit_x",-30f).putFloat("anchor11_edit_y",18f)
                        .putInt("size3_editw",dp(59)).putInt("size3_edith",dp(43));
                }
                ed.putBoolean("presetEditNormalized15",true).apply();
            }catch(JSONException e){throw new IllegalStateException(e);}
        }
        if(!prefs.getBoolean("xboxDpadCorrected16",false)){
            try{
                JSONObject xbox=findTemplate("default-xbox");
                if(xbox!=null){
                    JSONObject settings=xbox.getJSONObject("settings");
                    String raw=settings.optString("shortcutModels5",null),fixed=migrateXboxDpad(raw);
                    if(fixed!=null&&!fixed.equals(raw))settings.put("shortcutModels5",fixed);
                }
                SharedPreferences.Editor ed=prefs.edit();
                if("default-xbox".equals(activeTemplate)){
                    String raw=prefs.getString("shortcutModels5",null),fixed=migrateXboxDpad(raw);
                    if(fixed!=null&&!fixed.equals(raw))ed.putString("shortcutModels5",fixed);
                }
                ed.putBoolean("xboxDpadCorrected16",true).apply();
            }catch(JSONException e){android.util.Log.w("RemoteInput","Unable to migrate Xbox D-pad",e);}
        }
        persistTemplates();
    }
    private void applyTemplate(JSONObject t){applyTemplate(t,true);}
    private void applyTemplate(JSONObject t,boolean notify){
        JSONObject settings=t.optJSONObject("settings");if(settings==null)return;
        release.run();
        SharedPreferences.Editor ed=prefs.edit();
        writeTemplatePrefs(settings,ed);
        activeTemplate=t.optString("id");ed.putString(ACTIVE_TEMPLATE,activeTemplate).apply();
        if(editing)setEditing(false);
        readShortcuts();
        ArrayList<View> fixed=new ArrayList<>(controls);fixed.removeAll(shortcuts);
        for(View v:fixed){Position p=(Position)v.getTag();v.getLayoutParams().width=prefs.getInt("size3_"+p.id+"w",p.width);v.getLayoutParams().height=prefs.getInt("size3_"+p.id+"h",p.height);v.requestLayout();}
        loadShortcuts();applyAllStyles();restoreAll();keyboard.layoutKeys();keyboard.invalidate();persistTemplates();
        if(notify)Toast.makeText(game,tr("Template: "+t.optString("name")),Toast.LENGTH_SHORT).show();
    }
    private void switchTemplate(String id){switchTemplate(id,true);}
    private void switchTemplate(String id,boolean notify){
        if(id.equals(activeTemplate))return;
        JSONObject t=findTemplate(id);if(t==null){if(notify)Toast.makeText(game,tr("Template not found: "+id),Toast.LENGTH_SHORT).show();return;}
        saveActiveTemplate();applyTemplate(t,notify);
    }
    private void pickTemplate(String title,java.util.function.Consumer<String> chosen){
        String[] names=new String[templates.size()];for(int i=0;i<names.length;i++){JSONObject t=templates.get(i);names[i]=t.optString("name")+(t.optString("id").equals(activeTemplate)?tr(" (active)"):"");}
        new AlertDialog.Builder(game).setTitle(tr(title)).setItems(names,(d,i)->chosen.accept(templates.get(i).optString("id"))).setNegativeButton(tr("Cancel"),null).show();
    }
    private void nameTemplate(String title,String initial,java.util.function.Consumer<String> action){
        EditText input=new EditText(game);input.setSingleLine(true);input.setText(initial);input.selectAll();
        AlertDialog dlg=new AlertDialog.Builder(game).setTitle(tr(title)).setView(input).setPositiveButton(tr("Save"),null).setNegativeButton(tr("Cancel"),null).create();
        dlg.setOnShowListener(d->dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String name=input.getText().toString().trim();if(name.isEmpty()){input.setError(tr("Enter a name"));return;}dlg.dismiss();action.accept(name);}));dlg.show();
    }
    private void copyTemplate(){
        saveActiveTemplate();JSONObject t=findTemplate(activeTemplate);
        android.content.ClipboardManager cb=(android.content.ClipboardManager)game.getSystemService(Context.CLIPBOARD_SERVICE);
        cb.setPrimaryClip(android.content.ClipData.newPlainText("Moonlight Remote template",t.toString()));
        Toast.makeText(game,tr("Template copied to clipboard"),Toast.LENGTH_SHORT).show();
    }
    private JSONObject validateTemplate(String raw) throws JSONException {
        if(raw.length()>2000000)throw new JSONException("Template too large");
        JSONObject t=new JSONObject(raw);JSONObject set=t.getJSONObject("settings");
        if(!"MoonlightRemoteTemplate".equals(t.optString("format"))||t.optInt("version")!=1||!t.optString("id").matches("[A-Za-z0-9_-]{1,100}")||t.optString("name").trim().isEmpty())throw new JSONException("Invalid template format");
        java.util.Iterator<String> it=set.keys();
        while(it.hasNext()){
            String k=it.next();if(!templatePref(k))throw new JSONException("Unknown setting");
            Object v=set.get(k);
            boolean string=k.equals("shortcutModels5")||k.equals("shortcuts");
            boolean bool=k.equals(WIDE_LAYOUT)||k.equals(VISIBILITY_MIGRATED)||k.equals(DOUBLE_NUMBERS)||k.equals(DIRECT_TEXT)||k.equals("volumeMouse")||k.equals("koreanWinSpace")||k.startsWith("kb13_toggle_")||k.startsWith("kb13_drag_")||k.startsWith("kb13_glide_")||k.equals(KEY_PREVIEW_ENABLED)||k.equals(TEXT_BOLD)||k.equals(TEXT_IGNORE_ALPHA)||k.equals(KB_TEXT_IGNORE_ALPHA)||k.equals(KB_TEXT_AUTO)||k.equals(KB_TEXT_BOLD)||k.equals(KB_FRAME+"_enabled")||k.equals(KB_KEY_OUTLINE+"_enabled")||k.endsWith("_override")||k.endsWith("_outline")||k.endsWith("_outlineOverride")||k.endsWith("_roundnessOverride")||k.endsWith("_rgbOverride")||k.endsWith("_outlineStyleOverride")||k.equals(GLOBAL_USE_RGB)||k.equals(GLOBAL_USE_OUTLINE)||k.equals(GLOBAL_OUTLINE_ENABLED);
            if(string?!(v instanceof String):bool?!(v instanceof Boolean):!(v instanceof Number))throw new JSONException("Invalid setting type: "+k);
            if(k.startsWith("size3_")&&((Number)v).intValue()<=0)throw new JSONException("Invalid size");
            if(k.startsWith("anchor11_")){double n=((Number)v).doubleValue();if(!Double.isFinite(n)||Math.abs(n)>100000||(k.endsWith("_point")&&(n<0||n>7||n!=Math.rint(n)))||((k.endsWith("_w")||k.endsWith("_h"))&&n<=0))throw new JSONException("Invalid anchor setting");}
        }
        JSONArray rows=new JSONArray(set.getString("shortcutModels5"));if(rows.length()>500)throw new JSONException("Too many controls");
        HashSet<String> ids=new HashSet<>();
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);String id=row.getString("id"),f=row.getString("function"),type=row.optString("type","button");
            if(!id.matches("[A-Za-z0-9_-]{1,100}")||!ids.add(id)||id.equals("settings")||id.equals("edit")||id.equals("keyboardToggle"))throw new JSONException("Invalid control ID");
            if(type.equals("button")){if(!validAction(f))throw new JSONException("Invalid function");}
            else if(!type.equals("round")&&!type.equals("cross"))throw new JSONException("Invalid joystick type");
        }
        return t;
    }
    private void pasteTemplate(){
        android.content.ClipboardManager cb=(android.content.ClipboardManager)game.getSystemService(Context.CLIPBOARD_SERVICE);
        EditText input=new EditText(game);input.setMinLines(3);input.setMaxLines(8);input.setHint(tr("Paste template JSON"));
        if(cb.hasPrimaryClip()&&cb.getPrimaryClip()!=null&&cb.getPrimaryClip().getItemCount()>0)input.setText(cb.getPrimaryClip().getItemAt(0).coerceToText(game));
        AlertDialog dlg=new AlertDialog.Builder(game).setTitle(tr("Paste Template")).setView(input).setPositiveButton(tr("Import"),null).setNegativeButton(tr("Cancel"),null).create();
        dlg.setOnShowListener(d->dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                JSONObject imported=validateTemplate(input.getText().toString().trim());dlg.dismiss();JSONObject old=findTemplate(imported.getString("id"));
                if(old!=null)new AlertDialog.Builder(game).setTitle(tr("Replace "+old.optString("name")+"?")).setMessage(tr("Same template ID. Existing links will be preserved.")).setPositiveButton(tr("Replace"),(a,b)->installTemplate(imported)).setNegativeButton(tr("Cancel"),null).show();
                else installTemplate(imported);
            }catch(JSONException e){input.setError(tr(e.getMessage()));}
        }));dlg.show();
    }
    private void installTemplate(JSONObject t){
        saveActiveTemplate();JSONObject old=findTemplate(t.optString("id"));if(old!=null)templates.set(templates.indexOf(old),t);else templates.add(t);
        applyTemplate(t);
    }
    private void templateMenu(){
        saveActiveTemplate();
        String[] options={"Change Template","Copy Template","Paste Template","Duplicate Template","Rename Template","Delete Template"};
        new AlertDialog.Builder(game).setTitle(tr("Templates — "+templateName(activeTemplate))).setItems(tr(options),(d,i)->{
            if(i==0)pickTemplate("Change Template",this::switchTemplate);
            else if(i==1)copyTemplate();
            else if(i==2)pasteTemplate();
            else if(i==3)nameTemplate("New Template Name","",name->{saveActiveTemplate();String id=UUID.randomUUID().toString();templates.add(snapshot(id,name));activeTemplate=id;persistTemplates();});
            else if(i==4)pickTemplate("Rename Template",id->nameTemplate("Rename",templateName(id),name->{try{findTemplate(id).put("name",name);persistTemplates();loadShortcuts();}catch(JSONException e){throw new IllegalStateException(e);}}));
            else if(i==5)pickTemplate("Delete Template",id->{
                if(templates.size()<=1){Toast.makeText(game,tr("Keep at least one template"),Toast.LENGTH_SHORT).show();return;}
                new AlertDialog.Builder(game).setTitle(tr("Delete "+templateName(id)+"?")).setMessage(tr("Buttons targeting this ID will no longer work.")).setPositiveButton(tr("Delete"),(a,b)->{
                    if(id.equals(activeTemplate)){JSONObject next=null;for(JSONObject t:templates)if(!id.equals(t.optString("id"))){next=t;break;}templates.remove(findTemplate(id));applyTemplate(next);}
                    else{templates.remove(findTemplate(id));persistTemplates();loadShortcuts();}
                }).setNegativeButton(tr("Cancel"),null).show();
            });
        }).setNegativeButton(tr("Close"),null).show();
    }
    private void menu() {
        release.run();
        String[] options={"Templates: "+templateName(activeTemplate),"Add Button","Add Joystick","Add Joystick Zone",
            "Global Button Settings","Global Text Settings","Keyboard Settings","Volume Button Mouse: "+(prefs.getBoolean("volumeMouse",true)?"ON":"OFF"),
            "Settings language: "+(prefs.getBoolean(SETTINGS_ENGLISH,false)?"English":"한국어")};
        LinearLayout body=column();
        AlertDialog dialog=new AlertDialog.Builder(game).setTitle("BlueMap").setNeutralButton("Bluetooth",(d,i)->game.devices()).setView(scroll(body)).setNegativeButton(tr("Close"),null).create();
        for(int i=0;i<options.length;i++){
            if(i==0)heading(body,"Templates");
            else if(i==1)heading(body,"Add controls");
            else if(i==4)heading(body,"Appearance & keyboard");
            else if(i==7)heading(body,"Input settings");
            final int selected=i;
            TextView row=new TextView(game);row.setText(tr(options[i]));row.setTextSize(16);
            row.setGravity(Gravity.CENTER_VERTICAL);row.setMinHeight(dp(48));
            row.setPadding(dp(4),dp(8),dp(4),dp(8));row.setClickable(true);row.setFocusable(true);
            android.util.TypedValue ripple=new android.util.TypedValue();
            if(game.getTheme().resolveAttribute(android.R.attr.selectableItemBackground,ripple,true)&&ripple.resourceId!=0)row.setBackgroundResource(ripple.resourceId);
            body.addView(row,new LinearLayout.LayoutParams(-1,-2));
            row.setOnClickListener(v->{dialog.dismiss();openSettingsItem(selected);});
        }
        dialog.show();
    }
    private void openSettingsItem(int i){
            switch(i){
                case 0:templateMenu();break;
                case 1:addShortcut();break;
                case 2:addJoystick(false);break;
                case 3:addJoystick(true);break;
                case 4:globalButtonDialog();break;
                case 5:globalTextDialog();break;
                case 6:keyboardSettingsDialog();break;
                case 7:prefs.edit().putBoolean("volumeMouse",!prefs.getBoolean("volumeMouse",true)).apply();break;
                case 8:new AlertDialog.Builder(game).setTitle(tr("Settings language"))
                    .setSingleChoiceItems(new String[]{"한국어","English"},prefs.getBoolean(SETTINGS_ENGLISH,false)?1:0,(d,which)->{
                        prefs.edit().putBoolean(SETTINGS_ENGLISH,which==1).apply();d.dismiss();loadShortcuts();menu();
                    }).setNegativeButton(tr("Cancel"),null).show();break;
            }
    }

    private void globalButtonDialog(){
        LinearLayout body=column();
        heading(body,"Button fill");
        CheckBox useRgb=keyboardOption(body,"Use global button color",GLOBAL_USE_RGB,false);
        int rgb=globalButtonRgb();
        SeekBar r=slider(body,"Red",255,Color.red(rgb)),g=slider(body,"Green",255,Color.green(rgb)),b=slider(body,"Blue",255,Color.blue(rgb));
        Runnable updateRgb=()->{boolean on=useRgb.isChecked();r.setEnabled(on);g.setEnabled(on);b.setEnabled(on);};
        useRgb.setOnCheckedChangeListener((box,on)->updateRgb.run());updateRgb.run();
        SeekBar alpha=slider(body,"Button alpha",255,globalAlpha());
        heading(body,"Shape");
        CheckBox useRound=new CheckBox(game);useRound.setText(tr("Use global rounding"));useRound.setChecked(globalRounding()>=0);body.addView(useRound);
        SeekBar rounding=slider(body,"Corner radius %",100,globalRounding()<0?25:globalRounding());
        rounding.setEnabled(useRound.isChecked());useRound.setOnCheckedChangeListener((box,on)->rounding.setEnabled(on));
        heading(body,"Outline");
        CheckBox useOutline=keyboardOption(body,"Use global outline style",GLOBAL_USE_OUTLINE,false);
        CheckBox enabled=keyboardOption(body,"Enable outline",GLOBAL_OUTLINE_ENABLED,false);
        int outlineRgb=globalOutlineRgb();
        SeekBar or=slider(body,"Red",255,Color.red(outlineRgb)),og=slider(body,"Green",255,Color.green(outlineRgb)),ob=slider(body,"Blue",255,Color.blue(outlineRgb));
        SeekBar outlineAlpha=slider(body,"Outline alpha",255,globalOutlineAlpha());
        SeekBar outlineWidth=slider(body,"Width (dp)",12,globalOutlineWidth());
        Runnable updateOutline=()->{
            enabled.setEnabled(useOutline.isChecked());
            boolean on=useOutline.isChecked()&&enabled.isChecked();or.setEnabled(on);og.setEnabled(on);ob.setEnabled(on);outlineWidth.setEnabled(on);
            // Alpha has always been global unless overridden per control.
            outlineAlpha.setEnabled(true);
        };
        useOutline.setOnCheckedChangeListener((box,on)->updateOutline.run());enabled.setOnCheckedChangeListener((box,on)->updateOutline.run());updateOutline.run();
        heading(body,"Layout snapping");
        SeekBar snap=slider(body,"Snap unit (dp)",100,snapUnit());
        TextView hint=new TextView(game);hint.setText(tr("0 = off. Snap anchor-relative X/Y offsets and button width/height while editing. Existing layouts are not rearranged automatically. Screen edges and minimum size take priority."));hint.setTextSize(12);body.addView(hint);
        new AlertDialog.Builder(game).setTitle(tr("Global Button Settings")).setView(scroll(body)).setPositiveButton(tr("Save"),(d,i)->{
            prefs.edit().putBoolean(GLOBAL_USE_RGB,useRgb.isChecked()).putInt(GLOBAL_RGB,Color.rgb(r.getProgress(),g.getProgress(),b.getProgress()))
                .putFloat("shortcutAlpha",alpha.getProgress()/255f)
                .putInt(GLOBAL_ROUNDING,useRound.isChecked()?rounding.getProgress():-1)
                .putBoolean(GLOBAL_USE_OUTLINE,useOutline.isChecked()).putBoolean(GLOBAL_OUTLINE_ENABLED,enabled.isChecked())
                .putInt(GLOBAL_OUTLINE_RGB,Color.rgb(or.getProgress(),og.getProgress(),ob.getProgress()))
                .putInt("globalOutlineAlpha9",outlineAlpha.getProgress()).putInt(GLOBAL_OUTLINE_WIDTH,Math.max(1,outlineWidth.getProgress()))
                .putInt(SNAP_UNIT,snap.getProgress()).apply();
            applyAllStyles();
        }).setNegativeButton(tr("Cancel"),null).show();
    }

    private void globalTextDialog(){
        LinearLayout body=column();
        heading(body,"Label color & opacity");
        int rgb=globalTextRgb();
        SeekBar r=slider(body,"Red",255,Color.red(rgb)),g=slider(body,"Green",255,Color.green(rgb)),b=slider(body,"Blue",255,Color.blue(rgb));
        SeekBar a=slider(body,"Alpha",255,globalTextAlpha());
        CheckBox ignore=keyboardOption(body,"Ignore button opacity",TEXT_IGNORE_ALPHA,true);
        heading(body,"Typography");
        SeekBar size=slider(body,"Size (sp)",48,globalTextSize());
        CheckBox bold=new CheckBox(game);bold.setText(tr("Bold"));bold.setChecked(globalTextBold());body.addView(bold);
        TextView hint=new TextView(game);hint.setText(tr("When unchecked, text alpha is multiplied by the button\u0027s actual alpha. Keyboard keys retain their own appearance settings."));hint.setTextSize(12);body.addView(hint);
        new AlertDialog.Builder(game).setTitle(tr("Global Text Settings")).setView(scroll(body)).setPositiveButton(tr("Save"),(d,i)->{
            prefs.edit().putInt(TEXT_RGB,Color.rgb(r.getProgress(),g.getProgress(),b.getProgress())).putInt(TEXT_ALPHA,a.getProgress())
                .putInt(TEXT_SIZE,Math.max(6,size.getProgress())).putBoolean(TEXT_BOLD,bold.isChecked()).putBoolean(TEXT_IGNORE_ALPHA,ignore.isChecked()).apply();
            applyAllStyles();
        }).setNegativeButton(tr("Cancel"),null).show();
    }

    private static final int WHEEL_DELTA=120;
    private static final int MOVE_UP=-21,MOVE_LEFT=-22,MOVE_DOWN=-23,MOVE_RIGHT=-24,
        WHEEL_UP=-25,WHEEL_LEFT=-26,WHEEL_DOWN=-27,WHEEL_RIGHT=-28;
    private static final String[] XBOX_AXES={"Xbox LS Up","Xbox LS Left","Xbox LS Down","Xbox LS Right","Xbox RS Up","Xbox RS Left","Xbox RS Down","Xbox RS Right"};
    private static boolean axisCode(int k){return k<=-121&&k>=-128;}
    private int joyCode(String name){
        for(int i=0;i<XBOX_AXES.length;i++)if(XBOX_AXES[i].equalsIgnoreCase(name))return -121-i;
        switch(name){
            case "Mouse up":return MOVE_UP;case "Mouse left":return MOVE_LEFT;
            case "Mouse down":return MOVE_DOWN;case "Mouse right":return MOVE_RIGHT;
            case "Wheel up":return WHEEL_UP;case "Wheel left":return WHEEL_LEFT;
            case "Wheel down":return WHEEL_DOWN;case "Wheel right":return WHEEL_RIGHT;
            default:return key(name);
        }
    }
    private int[] joyParse(String raw){
        if(raw.isEmpty())return new int[0];
        String[] parts=raw.split("\\+");int[] codes=new int[parts.length];
        for(int i=0;i<parts.length;i++)codes[i]=joyCode(parts[i]);
        return codes;
    }
    private static boolean continuous(int code){return code<=-21&&code>=-28;}
    private final class DirectionEditor {
        final ArrayList<String> actions=new ArrayList<>();
        final Button button;
        final String title;
        DirectionEditor(LinearLayout body,String title,String value){
            this.title=title;
            if(!value.isEmpty())for(String action:value.split("\\+"))actions.add(action);
            LinearLayout row=new LinearLayout(game);row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label=new TextView(game);label.setText(tr(title));row.addView(label,new LinearLayout.LayoutParams(dp(72),-2));
            button=new Button(game);button.setAllCaps(false);
            row.addView(button,new LinearLayout.LayoutParams(0,-2,1));
            body.addView(row);button.setOnClickListener(v->editActions());refresh();
        }
        void refresh(){button.setText(actions.isEmpty()?tr("None"):android.text.TextUtils.join(" + ",tr(actions.toArray(new String[0]))));}
        String value(){return android.text.TextUtils.join("+",actions);}
        void editActions(){
            String[] options={"Add input","Remove last input","Clear mapping"};
            new AlertDialog.Builder(game).setTitle(tr(title)+": "+value()).setItems(tr(options),(d,i)->{
                if(i==0)pick();
                else if(i==1){if(!actions.isEmpty())actions.remove(actions.size()-1);refresh();}
                else{actions.clear();refresh();}
            }).setNegativeButton(tr("Done"),null).show();
        }
        void pick(){
            String[] groups={"Letters & numbers","Modifiers & navigation","Function keys","Mouse buttons","Mouse movement","Mouse wheel","Xbox buttons","Xbox analog sticks","Numpad","Symbols"};
            new AlertDialog.Builder(game).setTitle(tr(title)+" — "+tr("Add")).setItems(tr(groups),(d,i)->{
                String[] choices;
                switch(i){
                    case 0:choices="A B C D E F G H I J K L M N O P Q R S T U V W X Y Z 0 1 2 3 4 5 6 7 8 9".split(" ");break;
                    case 1:choices=MODIFIER_KEYS;break;
                    case 2:choices=FUNCTION_KEYS;break;
                    case 3:choices=new String[]{"LMB","RMB","MMB","Mouse4","Mouse5"};break;
                    case 4:choices=new String[]{"Mouse up","Mouse left","Mouse down","Mouse right"};break;
                    case 5:choices=new String[]{"Wheel up","Wheel left","Wheel down","Wheel right"};break;
                    case 6:choices=XBOX_KEYS;break;
                    case 8:choices=NUMPAD_KEYS;break;
                    case 9:choices=SYMBOL_KEYS;break;
                    default:choices=XBOX_AXES;break;
                }
                new AlertDialog.Builder(game).setTitle(tr(groups[i])).setItems(tr(choices),(a,b)->{if(!actions.contains(choices[b]))actions.add(choices[b]);refresh();}).setNegativeButton(tr("Cancel"),null).show();
            }).setNegativeButton(tr("Cancel"),null).show();
        }
    }
    private final class JoystickEditor {
        final DirectionEditor[] dirs=new DirectionEditor[4];
        final DirectionEditor center;
        final CheckBox tap,zone;
        final SeekBar speed,wheelSpeed,deadzone,zoneSize;
        final android.widget.RadioGroup type;
        final EditText label;
        JoystickEditor(LinearLayout body,Shortcut model){
            heading(body,"Joystick type");
            type=new android.widget.RadioGroup(game);type.setOrientation(LinearLayout.HORIZONTAL);
            android.widget.RadioButton round=new android.widget.RadioButton(game),cross=new android.widget.RadioButton(game);
            round.setId(View.generateViewId());round.setText(tr("Round stick"));cross.setId(View.generateViewId());cross.setText(tr("D-pad"));
            type.addView(round);type.addView(cross);type.check(model.type.equals("round")?round.getId():cross.getId());body.addView(type);
            type.setTag(round.getId());
            zone=new CheckBox(game);zone.setText(tr("Floating joystick (zone)"));zone.setChecked(model.zone);body.addView(zone);
            zoneSize=slider(body,"Joystick size (dp)",400,model.zoneStickSize);zoneSize.setEnabled(zone.isChecked());
            zone.setOnCheckedChangeListener((b,c)->zoneSize.setEnabled(c));
            label=new EditText(game);label.setSingleLine(true);label.setHint(tr("Button label (optional)"));label.setText(model.label);body.addView(label);
            heading(body,"Direction mappings");
            LinearLayout presets=new LinearLayout(game);String[] names={"WASD","Arrows","Mouse","Wheel"};
            for(int i=0;i<names.length;i++){final int p=i;Button b=new Button(game);b.setText(tr(names[i]));b.setTextSize(11);b.setPadding(0,0,0,0);
                presets.addView(b,new LinearLayout.LayoutParams(0,-2,1));b.setOnClickListener(v->preset(p));}
            body.addView(presets);
            LinearLayout xboxPresets=new LinearLayout(game);
            String[] xboxNames={"Xbox LS","Xbox RS","Xbox D-pad"};
            for(int i=0;i<xboxNames.length;i++){final int p=i+4;Button b=new Button(game);b.setText(tr(xboxNames[i]));b.setTextSize(11);b.setPadding(0,0,0,0);xboxPresets.addView(b,new LinearLayout.LayoutParams(0,-2,1));b.setOnClickListener(v->preset(p));}
            body.addView(xboxPresets);
            String[] titles={"↑ Up","← Left","↓ Down","→ Right"};
            for(int i=0;i<4;i++)dirs[i]=new DirectionEditor(body,titles[i],model.directions[i]);
            tap=new CheckBox(game);tap.setText(tr("Enable center tap"));tap.setChecked(model.centerEnabled);body.addView(tap);
            center=new DirectionEditor(body,"Center",model.center);center.button.setEnabled(tap.isChecked());
            tap.setOnCheckedChangeListener((b,c)->center.button.setEnabled(c));
            heading(body,"Dead zone");
            deadzone=slider(body,"Dead zone %",90,model.deadzone);
            type.setOnCheckedChangeListener((group,id)->{int value=deadzone.getProgress();if(id==cross.getId()&&value==10)deadzone.setProgress(3);else if(id==round.getId()&&value==3)deadzone.setProgress(10);});
            heading(body,"Mouse & scroll speed");
            speed=slider(body,"Mouse speed (px/s)",3000,model.speed);
            wheelSpeed=slider(body,"Scroll speed",2400,model.wheelSpeed);
        }
        void preset(int p){
            String[][] all={{"W","A","S","D"},{"Up","Left","Down","Right"},
                {"Mouse up","Mouse left","Mouse down","Mouse right"},{"Wheel up","Wheel left","Wheel down","Wheel right"},
                {"Xbox LS Up","Xbox LS Left","Xbox LS Down","Xbox LS Right"},{"Xbox RS Up","Xbox RS Left","Xbox RS Down","Xbox RS Right"},
                {"Xbox Up","Xbox Left","Xbox Down","Xbox Right"}};
            for(int i=0;i<4;i++){dirs[i].actions.clear();dirs[i].actions.add(all[p][i]);dirs[i].refresh();}
            if(p==4||p==5){type.check((Integer)type.getTag());tap.setChecked(true);center.actions.clear();center.actions.add(p==4?"Xbox L3":"Xbox R3");center.refresh();}
            else if(p==6){int roundId=(Integer)type.getTag();for(int i=0;i<type.getChildCount();i++)if(type.getChildAt(i).getId()!=roundId){type.check(type.getChildAt(i).getId());break;}tap.setChecked(false);center.actions.clear();center.refresh();}
        }
        boolean commit(Shortcut m){
            m.type=type.getCheckedRadioButtonId()==(Integer)type.getTag()?"round":"cross";
            m.label=label.getText().toString().trim();
            m.zone=zone.isChecked();m.zoneStickSize=Math.max(30,zoneSize.getProgress());
            for(int i=0;i<4;i++)m.directions[i]=dirs[i].value();
            m.centerEnabled=tap.isChecked();m.center=center.value();
            m.speed=Math.max(1,speed.getProgress());m.wheelSpeed=Math.max(1,wheelSpeed.getProgress());m.deadzone=deadzone.getProgress();
            return true;
        }
    }
    private void addJoystick(boolean zone){
        Shortcut model=new Shortcut("joystick_"+UUID.randomUUID(),"","");model.type="round";model.zone=zone;
        LinearLayout body=column();JoystickEditor editor=new JoystickEditor(body,model);
        new AlertDialog.Builder(game).setTitle(tr(zone?"Add Joystick Zone":"Add Joystick")).setView(scroll(body))
            .setPositiveButton(tr("Add"),(d,i)->{editor.commit(model);shortcutModels.add(model);saveShortcuts();loadShortcuts();})
            .setNegativeButton(tr("Cancel"),null).show();
    }
    private void addAxis(float[] axes,int k,float value){
        int i=-k-121,offset=i>=4?2:0;
        switch(i%4){case 0:axes[offset+1]+=value;break;case 1:axes[offset]-=value;break;case 2:axes[offset+1]-=value;break;case 3:axes[offset]+=value;break;}
    }
    private void normalizeAxes(float[] axes){
        for(int i=0;i<4;i+=2){float len=(float)Math.hypot(axes[i],axes[i+1]);if(len>1){axes[i]/=len;axes[i+1]/=len;}}
    }
    private short axisValue(float n){return (short)Math.round(clamp(n,-1,1)*(n<0?32768:32767));}
    private void reportAxes(){
        java.util.Arrays.fill(combinedAxes,0);
        for(View v:shortcuts)if(v instanceof Joystick){float[] a=((Joystick)v).axes;for(int i=0;i<4;i++)combinedAxes[i]+=a[i];}
        normalizeAxes(combinedAxes);game.sendOverlayAxes(axisValue(combinedAxes[0]),axisValue(combinedAxes[1]),axisValue(combinedAxes[2]),axisValue(combinedAxes[3]));
    }
    private final class Joystick extends View {
        final Shortcut model;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final int[][] codes=new int[4][];
        final java.util.LinkedHashSet<Integer> active=new java.util.LinkedHashSet<>();
        final float[] strength=new float[4],axes=new float[4],motionVector=new float[4],analogStrength=new float[4];
        final boolean hasContinuousMotion;
        int pointer=-1;
        float nx,ny,rx,ry,rw,rhw;
        int wheelDirection,hWheelDirection;
        float originX,originY;
        View indicator;
        long began,lastTick;
        boolean tapCandidate;
        final Runnable ticker=new Runnable(){public void run(){
            if(pointer<0)return;
            long now=android.os.SystemClock.uptimeMillis();
            float dt=Math.min(0.05f,Math.max(0,(now-lastTick)/1000f));lastTick=now;
            float[] v=vector();
            rx+=v[0]*model.speed*dt;ry+=v[1]*model.speed*dt;
            rw+=v[2]*model.wheelSpeed*dt;rhw+=v[3]*model.wheelSpeed*dt;
            // Preserve fractional wheel motion locally; send only whole wheel detents.
            int dx=(int)rx,dy=(int)ry;
            int w=(int)(rw/WHEEL_DELTA)*WHEEL_DELTA,hw=(int)(rhw/WHEEL_DELTA)*WHEEL_DELTA;
            rx-=dx;ry-=dy;rw-=w;rhw-=hw;
            game.sendOverlayMotion(dx,dy,w,hw);
            postDelayed(this,16);
        }};
        Joystick(Shortcut model){
            super(game);this.model=model;setClickable(true);setFocusable(false);setContentDescription(model.caption());
            boolean continuousMotion=false;
            for(int i=0;i<4;i++){
                codes[i]=joyParse(model.directions[i]);
                for(int code:codes[i])if(continuous(code))continuousMotion=true;
            }
            hasContinuousMotion=continuousMotion;
        }
        void attachIndicator(){
            if(!model.zone)return;
            indicator=new View(game){
                @Override protected void onDraw(Canvas c){drawStick(c,getWidth(),getHeight());}
            };
            indicator.setClickable(false);indicator.setFocusable(false);indicator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            indicator.setVisibility(View.GONE);
            int size=dp(model.zoneStickSize);
            layer.addView(indicator,new FrameLayout.LayoutParams(size,size,Gravity.TOP|Gravity.LEFT));
        }
        void dispose(){stop();if(indicator!=null){layer.removeView(indicator);indicator=null;}}
        void showIndicator(){
            if(indicator==null)return;
            int size=dp(model.zoneStickSize);
            indicator.setX(getX()+originX-size/2f);indicator.setY(getY()+originY-size/2f);
            indicator.setAlpha(1f);indicator.setVisibility(View.VISIBLE);indicator.bringToFront();indicator.invalidate();
        }
        private void applyVector(float[] v,int k,float amount){
            switch(k){
                case MOVE_UP:v[1]-=amount;break;case MOVE_DOWN:v[1]+=amount;break;
                case MOVE_LEFT:v[0]-=amount;break;case MOVE_RIGHT:v[0]+=amount;break;
                case WHEEL_UP:v[2]+=amount;break;case WHEEL_DOWN:v[2]-=amount;break;
                case WHEEL_LEFT:v[3]-=amount;break;case WHEEL_RIGHT:v[3]+=amount;break;
            }
        }
        float[] vector(){
            float[] v=motionVector;java.util.Arrays.fill(v,0);
            for(int i=0;i<4;i++)if(strength[i]>0)for(int k:codes[i])if(continuous(k))applyVector(v,k,strength[i]);
            float len=(float)Math.hypot(v[0],v[1]);if(len>1){v[0]/=len;v[1]/=len;}
            v[2]=clamp(v[2],-1,1);v[3]=clamp(v[3],-1,1);return v;
        }
        private int scrollDirection(float value){return value>0?1:value<0?-1:0;}
        private void updateWheelDirections(){
            float[] v=vector();
            int vertical=scrollDirection(v[2]),horizontal=scrollDirection(v[3]);
            int w=0,hw=0;
            // A new direction sends one notch immediately, so quick taps are recognized.
            // Do not carry an unfinished notch across neutral or a direction reversal.
            if(vertical!=wheelDirection){rw=0;wheelDirection=vertical;w=vertical*WHEEL_DELTA;}
            if(horizontal!=hWheelDirection){rhw=0;hWheelDirection=horizontal;hw=horizontal*WHEEL_DELTA;}
            if(w!=0||hw!=0)game.sendOverlayMotion(0,0,w,hw);
        }
        void update(float x,float y){
            float hw=Math.max(1,model.zone?dp(model.zoneStickSize)/2f:getWidth()/2f),hh=Math.max(1,model.zone?dp(model.zoneStickSize)/2f:getHeight()/2f);
            nx=clamp((x-(model.zone?originX:hw))/hw,-1,1);ny=clamp((y-(model.zone?originY:hh))/hh,-1,1);
            float len=(float)Math.hypot(nx,ny);
            if(len>1){nx/=len;ny/=len;len=1;}
            java.util.Arrays.fill(strength,0);
            if(len>model.deadzone/100f){
                tapCandidate=false;
                float ax=Math.abs(nx),ay=Math.abs(ny);
                boolean horizontal=ax>=ay*.4142f,vertical=ay>=ax*.4142f;
                boolean round=model.type.equals("round");
                if(horizontal)strength[nx<0?1:3]=round?ax:1;
                if(vertical)strength[ny<0?0:2]=round?ay:1;
            }
            java.util.LinkedHashSet<Integer> next=new java.util.LinkedHashSet<>();
            for(int i=0;i<4;i++)if(strength[i]>0)for(int k:codes[i])if(k!=0&&!continuous(k)&&!axisCode(k))next.add(k);
            ArrayList<Integer> old=new ArrayList<>(active);
            for(int i=old.size()-1;i>=0;i--){int k=old.get(i);if(!next.contains(k)){up(k);active.remove(k);}}
            for(int k:next)if(active.add(k))down(k);
            updateAxes(len);
            updateWheelDirections();
            invalidate();if(indicator!=null)indicator.invalidate();
        }
        void updateAxes(float len){
            java.util.Arrays.fill(axes,0);
            if(len>model.deadzone/100f){
                float[] amount=strength;
                if(model.type.equals("round")){
                    analogStrength[0]=Math.max(0,-ny);analogStrength[1]=Math.max(0,-nx);
                    analogStrength[2]=Math.max(0,ny);analogStrength[3]=Math.max(0,nx);amount=analogStrength;
                }
                for(int i=0;i<4;i++)for(int k:codes[i])if(axisCode(k))addAxis(axes,k,amount[i]);
                normalizeAxes(axes);
            }
            reportAxes();
        }
        void stop(){
            removeCallbacks(ticker);pointer=-1;nx=ny=rx=ry=rw=rhw=0;wheelDirection=hWheelDirection=0;tapCandidate=false;
            java.util.Arrays.fill(strength,0);
            ArrayList<Integer> old=new ArrayList<>(active);
            for(int i=old.size()-1;i>=0;i--)up(old.get(i));
            active.clear();java.util.Arrays.fill(axes,0);reportAxes();if(indicator!=null)indicator.setVisibility(View.GONE);invalidate();
        }
        void centerTap(){
            int[] actions=joyParse(model.center);
            float[] v=new float[4];
            for(int k:actions){if(continuous(k))applyVector(v,k,1);else if(axisCode(k))addAxis(axes,k,1);else down(k);}
            normalizeAxes(axes);reportAxes();
            game.sendOverlayMotion((int)(v[0]*model.speed*.08f),(int)(v[1]*model.speed*.08f),(int)(v[2]*WHEEL_DELTA),(int)(v[3]*WHEEL_DELTA));
            for(int i=actions.length-1;i>=0;i--)if(!continuous(actions[i])&&!axisCode(actions[i]))up(actions[i]);
            java.util.Arrays.fill(axes,0);reportAxes();
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            int a=e.getActionMasked(),i=e.getActionIndex();
            if(a==MotionEvent.ACTION_DOWN){
                // A fixed D-pad starts only inside its visible circular base.
                // Floating zones still accept the entire configured rectangular zone.
                if(!model.zone&&model.type.equals("cross")){
                    float hw=Math.max(1,getWidth()/2f),hh=Math.max(1,getHeight()/2f);
                    float dx=(e.getX()-hw)/hw,dy=(e.getY()-hh)/hh;
                    if(dx*dx+dy*dy>1f)return false;
                }
                pointer=e.getPointerId(0);began=lastTick=android.os.SystemClock.uptimeMillis();tapCandidate=true;
                if(model.zone){originX=e.getX();originY=e.getY();showIndicator();}
                update(e.getX(),e.getY());if(hasContinuousMotion)post(ticker);return true;
            }
            if(a==MotionEvent.ACTION_MOVE){int n=e.findPointerIndex(pointer);if(n>=0)update(e.getX(n),e.getY(n));}
            if(a==MotionEvent.ACTION_UP||(a==MotionEvent.ACTION_POINTER_UP&&e.getPointerId(i)==pointer)){
                boolean tap=pointer>=0&&tapCandidate&&model.centerEnabled&&android.os.SystemClock.uptimeMillis()-began<400;
                stop();if(tap)centerTap();
            }else if(a==MotionEvent.ACTION_CANCEL)stop();
            return true;
        }
        @Override protected void onDetachedFromWindow(){stop();super.onDetachedFromWindow();}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            if(model.zone){
                if(editing){
                    float w=getWidth(),h=getHeight();paint.setStyle(Paint.Style.FILL);paint.setColor(buttonRgb(this));paint.setAlpha(75);
                    c.drawRect(0,0,w,h,paint);paint.setColor(0xffb0c5dc);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));
                    c.drawRect(dp(1),dp(1),w-dp(1),h-dp(1),paint);paint.setStyle(Paint.Style.FILL);
                    paint.setTextAlign(Paint.Align.CENTER);applyLabelStyle(paint,this);
                    c.drawText(model.caption(),w/2,h/2-(paint.ascent()+paint.descent())/2,paint);
                }
                if(outlineEnabled(this))drawRectStyle(c,this,getWidth(),getHeight(),false,true);
                return;
            }
            drawStick(c,getWidth(),getHeight());
        }
        void drawStick(Canvas c,float w,float h){
            float cx=w/2,cy=h/2;
            int alpha=buttonAlpha(this),color=withAlpha(buttonRgb(this),alpha);paint.setStyle(Paint.Style.FILL);paint.setColor(color);
            boolean round=model.type.equals("round");
            if(round){
                c.drawOval(1,1,w-1,h-1,paint);
                paint.setColor(withAlpha(0xffb0b9c6,alpha));paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));
                c.drawOval(w*.12f,h*.12f,w*.88f,h*.88f,paint);paint.setStyle(Paint.Style.FILL);
                paint.setColor(withAlpha(0xff79899d,alpha));
                float tx=cx+nx*w*.28f,ty=cy+ny*h*.28f;
                c.drawOval(tx-w*.19f,ty-h*.19f,tx+w*.19f,ty+h*.19f,paint);
            }else{
                // Draw the circular base and the raised cross in one alpha layer,
                // so their overlap never makes a transparent control more opaque.
                int layerSave=c.saveLayerAlpha(0,0,w,h,alpha);
                int base=buttonRgb(this);
                int darker=Color.rgb(Math.round(Color.red(base)*.66f),Math.round(Color.green(base)*.66f),Math.round(Color.blue(base)*.66f));
                paint.setStyle(Paint.Style.FILL);paint.setColor(darker);
                c.drawOval(0,0,w,h,paint);
                // Highlight the diagonal sector between both pressed arms.
                float[] angle={225,315,45,135};
                int[][] pairs={{0,1},{0,3},{2,3},{2,1}};
                paint.setColor(0xff657e99);
                for(int j=0;j<4;j++)if(strength[pairs[j][0]]>0&&strength[pairs[j][1]]>0)
                    c.drawArc(1,1,w-1,h-1,angle[j]-22.5f,45,true,paint);
                float left=w/3,right=2*w/3,top=h/3,bottom=2*h/3;
                float corner=Math.min(radius(this,w/3,h/3),Math.min(w,h)/6);
                paint.setColor(base);
                c.drawRoundRect(left,0,right,h,corner,corner,paint);
                c.drawRoundRect(0,top,w,bottom,corner,corner,paint);
                float[][] rects={{left,0,right,top},{0,top,left,bottom},{left,bottom,right,h},{right,top,w,bottom}};
                for(int i=0;i<4;i++)if(strength[i]>0){float[] r=rects[i];paint.setColor(0xff7898bb);
                    c.drawRoundRect(r[0]+1,r[1]+1,r[2]-1,r[3]-1,corner,corner,paint);}
                paint.setColor(0xffa9b7c6);paint.setTypeface(android.graphics.Typeface.DEFAULT);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(Math.min(w,h)*.19f);
                String[] arrows={"↑","←","↓","→"};
                for(int i=0;i<4;i++){float[] r=rects[i];c.drawText(arrows[i],(r[0]+r[2])/2,(r[1]+r[3])/2-(paint.ascent()+paint.descent())/2,paint);}
                c.restoreToCount(layerSave);
            }
            if(outlineEnabled(this)){
                float st=Math.min(outlineWidth(this),Math.min(w,h)/4),in=st/2;
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(st);paint.setColor(outlineColor(this));
                c.drawOval(in,in,w-in,h-in,paint);
                paint.setStyle(Paint.Style.FILL);
            }
            if(model.centerEnabled){paint.setColor(withAlpha(0xffd7e0e8,alpha));c.drawCircle(cx,cy,Math.min(w,h)*.035f,paint);}
            if(!model.label.isEmpty()){applyLabelStyle(paint,this);paint.setTextAlign(Paint.Align.CENTER);c.drawText(model.label,cx,cy-(paint.ascent()+paint.descent())/2,paint);}
        }
    }
    private final class KeyboardColorEditor {
        final SeekBar r,g,b,a;
        final String prefix;
        KeyboardColorEditor(LinearLayout body,String title,String prefix,int rgb,int alpha){
            this.prefix=prefix;heading(body,title);
            r=slider(body,"Red",255,Color.red(rgb));g=slider(body,"Green",255,Color.green(rgb));
            b=slider(body,"Blue",255,Color.blue(rgb));a=slider(body,"Alpha",255,alpha);
        }
        void save(SharedPreferences.Editor ed){
            ed.putInt(prefix+"_rgb",Color.rgb(r.getProgress(),g.getProgress(),b.getProgress()));
            ed.putInt(prefix+"_a",a.getProgress());
        }
    }
    private final class KeyboardOutlineEditor {
        final String prefix;
        final CheckBox enabled;
        final SeekBar r,g,b,a,width;
        KeyboardOutlineEditor(LinearLayout body,String title,String prefix){
            this.prefix=prefix;heading(body,title);
            enabled=keyboardOption(body,"Enable outline",prefix+"_enabled",false);
            int rgb=keyboardColor(prefix,Color.WHITE);
            r=slider(body,"Red",255,Color.red(rgb));g=slider(body,"Green",255,Color.green(rgb));
            b=slider(body,"Blue",255,Color.blue(rgb));a=slider(body,"Alpha",255,keyboardAlpha(prefix,255));
            width=slider(body,"Width (dp)",12,prefs.getInt(prefix+"_width",1));
            Runnable update=()->{boolean on=enabled.isChecked();r.setEnabled(on);g.setEnabled(on);b.setEnabled(on);a.setEnabled(on);width.setEnabled(on);};
            enabled.setOnCheckedChangeListener((box,on)->update.run());update.run();
        }
        void save(SharedPreferences.Editor ed){
            ed.putBoolean(prefix+"_enabled",enabled.isChecked()).putInt(prefix+"_rgb",Color.rgb(r.getProgress(),g.getProgress(),b.getProgress()))
              .putInt(prefix+"_a",a.getProgress()).putInt(prefix+"_width",Math.max(1,width.getProgress()));
        }
    }
    private int keyboardColor(String prefix,int fallback){return prefs.getInt(prefix+"_rgb",fallback)|0xff000000;}
    private int keyboardAlpha(String prefix,int fallback){return Math.max(0,Math.min(255,prefs.getInt(prefix+"_a",fallback)));}
    private CheckBox keyboardOption(LinearLayout body,String label,String key,boolean fallback){
        CheckBox b=new CheckBox(game);b.setText(tr(label));b.setChecked(prefs.getBoolean(key,fallback));body.addView(b);return b;
    }
    private boolean toggleModifier(int k){
        if(k==KeyEvent.KEYCODE_CTRL_LEFT)return prefs.getBoolean("kb13_toggle_ctrl",true);
        if(k==KeyEvent.KEYCODE_SHIFT_LEFT)return prefs.getBoolean("kb13_toggle_shift",true);
        if(k==KeyEvent.KEYCODE_ALT_LEFT)return prefs.getBoolean("kb13_toggle_alt",true);
        return false;
    }
    private void keyboardSettingsDialog(){
        LinearLayout body=column();
        heading(body,"Layout & input");
        boolean englishUI=prefs.getBoolean(SETTINGS_ENGLISH,false);
        CheckBox wide=keyboardOption(body,englishUI?"Wide split keyboard":"와이드 키배열",WIDE_LAYOUT,false);
        SeekBar centerGap=slider(body,englishUI?"Center gap (%)":"중앙 간격 (%)",40,prefs.getInt(WIDE_GAP,20));
        centerGap.setEnabled(wide.isChecked());
        wide.setOnCheckedChangeListener((box,on)->centerGap.setEnabled(on));
        CheckBox doubleNumbers=keyboardOption(body,"Two rows of numbers and symbols",DOUBLE_NUMBERS,false);
        CheckBox direct=keyboardOption(body,"Direct text input (local Hangul composition)",DIRECT_TEXT,false);direct.setChecked(false);direct.setVisibility(View.GONE);
        CheckBox winSpace=keyboardOption(body,"Switch remote IME with Win+Space instead of Right Alt","koreanWinSpace",false);
        CheckBox localKorean=new CheckBox(game);localKorean.setText(tr("Local Korean keyboard"));localKorean.setChecked(korean);body.addView(localKorean);
        TextView directHint=new TextView(game);directHint.setText(tr("Direct mode sends Unicode text in both languages. Korean is composed locally. Remote IME switching is disabled; shortcuts still use physical keys. Intended for text fields, not games."));directHint.setTextSize(12);body.addView(directHint);
        heading(body,"Drag input");
        CheckBox wasd=keyboardOption(body,"Enable WASD drag","kb13_drag_wasd",false);
        Runnable updateDirect=()->{winSpace.setEnabled(!direct.isChecked());wasd.setEnabled(!direct.isChecked());};
        direct.setOnCheckedChangeListener((box,on)->updateDirect.run());updateDirect.run();
        CheckBox arrows=keyboardOption(body,"Enable arrow key drag","kb13_drag_arrows",false);
        KeyboardColorEditor background=new KeyboardColorEditor(body,"Keyboard background","kb13_bg",keyboardColor("kb13_bg",0xff1a222d),keyboardAlpha("kb13_bg",prefs.getInt("kb4_bg",217)));
        KeyboardColorEditor key1=new KeyboardColorEditor(body,"Key 1 — Characters & Space","kb13_key1",keyboardColor("kb13_key1",0xff414c5a),keyboardAlpha("kb13_key1",prefs.getInt("kb4_keys",233)));
        KeyboardColorEditor key2=new KeyboardColorEditor(body,"Key 2 — Special keys","kb13_key2",keyboardColor("kb13_key2",0xff303b49),keyboardAlpha("kb13_key2",prefs.getInt("kb4_keys",233)));
        KeyboardColorEditor textStyle=new KeyboardColorEditor(body,"Keyboard text","kb13_text",keyboardColor(KB_TEXT,Color.WHITE),keyboardAlpha(KB_TEXT,255));
        CheckBox automatic=keyboardOption(body,"Automatic text color (contrast)",KB_TEXT_AUTO,true);
        Runnable updateTextColor=()->{boolean custom=!automatic.isChecked();textStyle.r.setEnabled(custom);textStyle.g.setEnabled(custom);textStyle.b.setEnabled(custom);};
        automatic.setOnCheckedChangeListener((box,on)->updateTextColor.run());updateTextColor.run();
        CheckBox ignore=keyboardOption(body,"Ignore key opacity",KB_TEXT_IGNORE_ALPHA,false);
        SeekBar size=slider(body,"Size (sp)",48,prefs.getInt(KB_TEXT_SIZE,16));
        CheckBox bold=keyboardOption(body,"Bold",KB_TEXT_BOLD,false);
        KeyboardOutlineEditor frame=new KeyboardOutlineEditor(body,"Keyboard outer outline",KB_FRAME);
        KeyboardOutlineEditor keyOutline=new KeyboardOutlineEditor(body,"Individual key outlines",KB_KEY_OUTLINE);
        heading(body,"Key feedback");
        CheckBox highlight=keyboardOption(body,"Show typed characters",KEY_PREVIEW_ENABLED,true);
        TextView hint=new TextView(game);hint.setText(tr("Shows recent characters above the keyboard. WASD previews are hidden when WASD drag input is enabled."));hint.setTextSize(12);body.addView(hint);
        heading(body,"Modifier toggle mode");
        CheckBox ctrl=keyboardOption(body,"Ctrl","kb13_toggle_ctrl",true);
        CheckBox shift=keyboardOption(body,"Shift","kb13_toggle_shift",true);
        CheckBox alt=keyboardOption(body,"Alt","kb13_toggle_alt",true);
        CheckBox autoRelease=keyboardOption(body,"Auto-release toggled modifiers",AUTO_RELEASE_MODIFIERS,true);
        TextView autoHint=new TextView(game);autoHint.setText(tr("Release toggled Ctrl, Shift and Alt when another key is released. Other toggle keys do not trigger this."));autoHint.setTextSize(12);body.addView(autoHint);
        heading(body,"Glide typing — Powered by FUTO Swipe");
        CheckBox glide=keyboardOption(body,"Enable English glide typing", "kb13_glide_enabled",false);
        CheckBox livePreview=keyboardOption(body,"Live suggestions while gliding", "kb13_glide_live",true);
        CheckBox autoCommit=keyboardOption(body,"Automatically enter first candidate", "kb13_glide_auto",true);
        CheckBox autoSpace=keyboardOption(body,"Append space after glide", "kb13_glide_space",false);
        CheckBox coding=keyboardOption(body,"Include C# / Unity dictionary", "kb13_glide_code",true);
        CheckBox english=keyboardOption(body,"Include general English dictionary", "kb13_glide_english",true);
        Button dictionary=new Button(game);dictionary.setText(tr("Edit custom glide dictionary"));body.addView(dictionary);
        dictionary.setOnClickListener(v->editGlideDictionary());
        TextView glideHint=new TextView(game);glideHint.setText(tr("Swipe letters; tap the candidate bar to correct the last word. Glide overrides WASD drag while enabled in English. Turn it off for games. Correction assumes the remote caret has not moved."));glideHint.setTextSize(12);body.addView(glideHint);
        Runnable updateGlide=()->{boolean enabled=glide.isChecked();
            for(View child:new View[]{livePreview,autoCommit,autoSpace,coding,english,dictionary,glideHint})child.setEnabled(enabled);
            glideHint.setAlpha(enabled?1f:.5f);
        };
        glide.setOnCheckedChangeListener((box,on)->updateGlide.run());updateGlide.run();
        new AlertDialog.Builder(game).setTitle(tr("Keyboard Settings")).setView(scroll(body)).setPositiveButton(tr("Save"),(d,i)->{
            release.run();SharedPreferences.Editor ed=prefs.edit();
            background.save(ed);key1.save(ed);key2.save(ed);textStyle.save(ed);frame.save(ed);keyOutline.save(ed);
            ed.putBoolean(KB_TEXT_AUTO,automatic.isChecked()).putBoolean(KB_TEXT_IGNORE_ALPHA,ignore.isChecked()).putInt(KB_TEXT_SIZE,Math.max(6,size.getProgress())).putBoolean(KB_TEXT_BOLD,bold.isChecked());
            ed.putBoolean(KEY_PREVIEW_ENABLED,highlight.isChecked()).putBoolean("kb13_toggle_ctrl",ctrl.isChecked()).putBoolean("kb13_toggle_shift",shift.isChecked()).putBoolean("kb13_toggle_alt",alt.isChecked())
                .putBoolean(AUTO_RELEASE_MODIFIERS,autoRelease.isChecked())
                .putBoolean("kb13_drag_wasd",wasd.isChecked()).putBoolean("kb13_drag_arrows",arrows.isChecked())
                .putBoolean(WIDE_LAYOUT,wide.isChecked()).putInt(WIDE_GAP,centerGap.getProgress())
                .putBoolean(DOUBLE_NUMBERS,doubleNumbers.isChecked()).putBoolean(DIRECT_TEXT,direct.isChecked())
                .putBoolean("koreanWinSpace",winSpace.isChecked());
            ed.putBoolean("kb13_glide_enabled",glide.isChecked()).putBoolean("kb13_glide_live",livePreview.isChecked()).putBoolean("kb13_glide_auto",autoCommit.isChecked()).putBoolean("kb13_glide_space",autoSpace.isChecked()).putBoolean("kb13_glide_code",coding.isChecked()).putBoolean("kb13_glide_english",english.isChecked()).apply();
            korean=localKorean.isChecked();keyboard.restore();keyboard.layoutKeys();keyboard.invalidate();
        }).setNegativeButton(tr("Cancel"),null).show();
    }
    private void editGlideDictionary(){
        EditText words=new EditText(game);
        words.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        words.setGravity(Gravity.TOP|Gravity.LEFT);words.setMinLines(8);words.setMaxLines(16);
        words.setText(prefs.getString("glide_custom_words",""));
        words.setHint(tr("One word per line, or pattern<TAB>output<TAB>weight (1–255)"));
        new AlertDialog.Builder(game).setTitle(tr("Custom glide dictionary")).setView(words)
            .setPositiveButton(tr("Save"),(d,i)->{prefs.edit().putString("glide_custom_words",words.getText().toString()).apply();keyboard.invalidateCorrection();})
            .setNegativeButton(tr("Cancel"),null).show();
    }
    private final class Keyboard extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final GlideEngine glideEngine=new GlideEngine(game);
        private final ArrayList<GlideEngine.Point> glidePath=new ArrayList<>();
        private final ArrayList<String> candidates=new ArrayList<>();
        private final ArrayList<String> liveCandidates=new ArrayList<>();
        private static final long LIVE_INTERVAL_MS=110;
        // One preview inference at a time, with no accumulated queue.
        private final java.util.concurrent.ThreadPoolExecutor liveWorker=
            new java.util.concurrent.ThreadPoolExecutor(0,1,15,java.util.concurrent.TimeUnit.SECONDS,
                new java.util.concurrent.LinkedBlockingQueue<Runnable>());
        private final android.os.Handler liveHandler=new android.os.Handler(android.os.Looper.getMainLooper());
        private long glideGeneration=0;
        private boolean liveBusy=false;
        private int liveLastSize=0;
        private long liveLastRequest=0;
        private final Runnable liveTick=()->maybePreview();
        private int glidePointer=-1,candidatePointer=-1,candidateIndex=-1;
        private KeyCell glideStart;
        private boolean gliding;
        private long glideTime;
        private String committedGlide="";
        private boolean glideCommitted;
        private float glideBar;
        private final ArrayList<KeyCell> cells=new ArrayList<>();
        private final HashMap<Integer,Integer> fingers=new HashMap<>(),dragGroups=new HashMap<>(),textFingers=new HashMap<>();
        private final HangulComposer composer=new HangulComposer();
        private final HashSet<Integer> modifierReleasePointers=new HashSet<>();
        private final ArrayList<KeyPreview> previews=new ArrayList<>();
        private final Paint previewPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private View previewLayer;
        private int tl=-1,br=-1,drag=-1;
        private boolean resizing, cornerMoved;
        private float ax,ay,bx,by,sx,sy,ex,ey,dx,dy,ox,oy;
        private final int SHIFT=KeyEvent.KEYCODE_SHIFT_LEFT;
        private final class KeyCell {
            final String normal,shifted;final int code;final RectF box,hitBox;
            final boolean key1, symbol;
            KeyCell(String n,String s,int k,RectF r,RectF hit){this(n,s,k,r,hit,false);}
            KeyCell(String n,String s,int k,RectF r,RectF hit,boolean symbol){normal=n;shifted=s;code=k;box=r;hitBox=hit;this.symbol=symbol;key1=symbol||n.equals("Space")||(n.length()==1&&k>0&&k!=KeyEvent.KEYCODE_DPAD_UP&&k!=KeyEvent.KEYCODE_DPAD_DOWN&&k!=KeyEvent.KEYCODE_DPAD_LEFT&&k!=KeyEvent.KEYCODE_DPAD_RIGHT);}
        }
        @Override public boolean dispatchTouchEvent(MotionEvent e){
            // Wide keys have their own pointer stream. Let the layer target views below the gap.
            return !split&&super.dispatchTouchEvent(e);
        }
        Keyboard(){super(game);setFocusable(false);setClickable(true);setContentDescription("Floating remote keyboard");}
        private final class KeyPreview {
            final String label;final long time;
            float fromSlot,targetSlot;
            long slideStarted;
            KeyPreview(String label,long now){this.label=label;time=now;slideStarted=now;}
            float slotAt(long now){
                float t=clamp((now-slideStarted)/145f,0,1);
                float ease=1-(1-t)*(1-t)*(1-t);
                return fromSlot+(targetSlot-fromSlot)*ease;
            }
            void pushLeft(long now){fromSlot=slotAt(now);targetSlot-=1;slideStarted=now;}
        }
        void attachPreview(){
            previewLayer=new View(game){
                @Override protected void onDraw(Canvas c){
                    if(!keyboardOpen||hidden){previews.clear();return;}
                    long now=android.os.SystemClock.uptimeMillis();
                    float size=Math.max(dp(17),Math.min(dp(32),Keyboard.this.getHeight()/5f*.85f));
                    previewPaint.setTextAlign(Paint.Align.CENTER);previewPaint.setTextSize(size);
                    previewPaint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    float center=Keyboard.this.getX()+Keyboard.this.getWidth()/2f;
                    float baseline=Math.max(-previewPaint.ascent()+dp(2),Keyboard.this.getY()-dp(5));
                    float advance=Math.max(size*.85f,previewPaint.measureText("W")+dp(3));
                    for(int i=0;i<previews.size();){
                        KeyPreview v=previews.get(i);float age=now-v.time;
                        if(age>=1050){previews.remove(i);continue;}
                        float a=age<=300?1f:1f-(age-300)/750f;
                        float x=center+v.slotAt(now)*advance;
                        if(x<Keyboard.this.getX()+size/2f){previews.remove(i);continue;}
                        previewPaint.setColor(withAlpha(Color.WHITE,Math.round(255*a)));
                        previewPaint.setShadowLayer(dp(2),0,dp(1),withAlpha(Color.BLACK,Math.round(220*a)));
                        c.drawText(v.label,x,baseline,previewPaint);
                        i++;
                    }
                    if(!previews.isEmpty())postInvalidateOnAnimation();
                }
            };
            previewLayer.setClickable(false);previewLayer.setFocusable(false);previewLayer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            layer.addView(previewLayer,new FrameLayout.LayoutParams(-1,-1,Gravity.TOP|Gravity.LEFT));
        }
        void preview(KeyCell cell,String label){
            // Only printable character keys. Space is intentionally invisible.
            if(previewLayer==null||!cell.key1||cell.code==KeyEvent.KEYCODE_SPACE||!prefs.getBoolean(KEY_PREVIEW_ENABLED,true))return;
            if(!directText()&&isWasd(cell.code)&&prefs.getBoolean("kb13_drag_wasd",false))return;
            long now=android.os.SystemClock.uptimeMillis();
            for(int i=previews.size()-1;i>=0;i--)if(now-previews.get(i).time>=1050)previews.remove(i);
            for(KeyPreview v:previews)v.pushLeft(now);
            while(previews.size()>=12)previews.remove(0);
            previews.add(new KeyPreview(label,now));previewLayer.bringToFront();previewLayer.invalidate();
        }
        // Stored kb2_h is the six-row equivalent height, so switching layout
        // never compounds the scale or silently overwrites the user's resize.
        private int minimumHeight(int screenHeight){return Math.min(dp(expandedKeyboard()?138:115),screenHeight);}
        private float grip(){return Math.min(dp(22),getHeight()*.12f);}
        private void rect(float x,float y,float w,float h) {
            int rw=layer.getWidth(),rh=layer.getHeight();if(rw<=0||rh<=0)return;
            w=clamp(w,Math.min(dp(260),rw),rw);h=clamp(h,minimumHeight(rh),rh);
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)getLayoutParams();
            int iw=Math.round(w),ih=Math.round(h);
            if(lp.width!=iw||lp.height!=ih){lp.width=iw;lp.height=ih;setLayoutParams(lp);}
            setX(clamp(x,0,rw-iw));setY(clamp(y,0,rh-ih));
        }
        void restore() {
            int rw=layer.getWidth(),rh=layer.getHeight();if(rw==0||rh==0)return;
            float w=clamp(prefs.getFloat("kb2_w",.78f)*rw,Math.min(dp(260),rw),rw);
            float h=clamp(prefs.getFloat("kb2_h",.59f)*rh*(expandedKeyboard()?1f:5f/6f),minimumHeight(rh),rh);
            rect(prefs.getFloat("kb2_x",.5f)*(rw-w),prefs.getFloat("kb2_y",.75f)*(rh-h),w,h);
        }
        private void saveRect() {
            int w=getLayoutParams().width,h=getLayoutParams().height;
            prefs.edit().putFloat("kb2_w",w/(float)Math.max(1,layer.getWidth()))
                .putFloat("kb2_h",h/(float)Math.max(1,layer.getHeight())*(expandedKeyboard()?1f:6f/5f))
                .putFloat("kb2_x",getX()/Math.max(1,layer.getWidth()-w))
                .putFloat("kb2_y",getY()/Math.max(1,layer.getHeight()-h)).apply();
        }
        void cancelPointers(){finishComposition();textFingers.clear();resetGlide();invalidateCorrection();fingers.clear();dragGroups.clear();modifierReleasePointers.clear();previews.clear();if(previewLayer!=null)previewLayer.invalidate();tl=br=drag=-1;resizing=false;cornerMoved=false;}
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){super.onSizeChanged(w,h,ow,oh);resetGlide();invalidateCorrection();layoutKeys();}
        private static final float KEYBOARD_UNITS=15.25f;
        private boolean split;
        private float halfWidth,rightStart,unitWide,centerGapPx;
        private static final float NUMBER_CUT=6.75f, LOWER_CUT=7.25f;
        private float wideEdge(float u,boolean right){
            return u*unitWide+(right?centerGapPx:0);
        }
        private float spaceReach(){return Math.min(unitWide*.45f,centerGapPx*.18f);}
        private void layoutKeys(){
            split=prefs.getBoolean(WIDE_LAYOUT,false);
            centerGapPx=split?getWidth()*(clamp(prefs.getInt(WIDE_GAP,20),0,40)/100f):0;
            unitWide=(getWidth()-centerGapPx)/15f;
            halfWidth=wideEdge(NUMBER_CUT,false);
            rightStart=wideEdge(NUMBER_CUT,true);
            cells.clear();glideBar=expandedKeyboard()?getHeight()/6f:0;
            float h=(getHeight()-glideBar)/5f;
            if(h<=0||getWidth()<=0)return;
            // Optional shifted-number row; glide alone reserves an empty candidate strip.
            if(glideBar>0&&prefs.getBoolean(DOUBLE_NUMBERS,false))layoutSymbolKeys();
            // Preserve the alphabet stagger; align wide Up and Down exactly.
            row(0,h,new String[]{"Esc","1","2","3","4","5","6","7","8","9","0","-","=","<-"},
                new String[]{"Esc","!","@","#","$","%","^","&","*","(",")","_","+","<-"},
                new float[]{1.25f,1,1,1,1,1,1,1,1,1,1,1,1,2});
            row(h,h,new String[]{"Tab","q","w","e","r","t","y","u","i","o","p","[","]","\\","\u0060"},
                new String[]{"Tab","Q","W","E","R","T","Y","U","I","O","P","{","}","|","~"},
                new float[]{1.5f,1,1,1,1,1,1,1,1,1,1,1,1,1,.75f});
            row(h*2,h,new String[]{"Caps","a","s","d","f","g","h","j","k","l",";","'","Enter"},
                new String[]{"Caps","A","S","D","F","G","H","J","K","L",":","\"","Enter"},
                new float[]{1.75f,1,1,1,1,1,1,1,1,1,1,1,2.5f});
            row(h*3,h,new String[]{"Shift","z","x","c","v","b","n","m",",",".","/","↑",""},
                new String[]{"Shift","Z","X","C","V","B","N","M","<",">","?","↑",""},
                new float[]{2.25f,1,1,1,1,1,1,1,1,1,1,1.5f,1.5f});
            row(h*4,h,new String[]{"Ctrl","Win","Alt","Space","한/영","←","↓","→"},
                new String[]{"Ctrl","Win","Alt","Space","한/영","←","↓","→"},
                new float[]{1.25f,1.25f,1.25f,5.75f,1.25f,1.5f,1.5f,1.5f});
        }
        private float stripStart(){return split?unitWide*1.75f:getWidth()*1.25f/KEYBOARD_UNITS;}
        private float stripEnd(){return split?wideEdge(13.25f,true):getWidth()*(KEYBOARD_UNITS-2f)/KEYBOARD_UNITS;}
        private boolean topGrip(float x,float y){float g=Math.min(grip(),stripStart());return x>=0&&x<g&&y>=0&&y<Math.min(g,glideBar>0?glideBar:getHeight()/5f);}
        private void layoutSymbolKeys(){
            String base="1234567890-=", symbols="!@#$%^&*()_+";
            float unit=getWidth()/KEYBOARD_UNITS;
            float gap=Math.min(dp(1),Math.min(unit,glideBar)*.08f);
            for(int i=0;i<symbols.length();i++){
                float left=numberEdge(i,i>=5),right=numberEdge(i+1,i>=5);
                String label=String.valueOf(symbols.charAt(i));
                cells.add(new KeyCell(label,label,key(String.valueOf(base.charAt(i))),
                    new RectF(left+gap,gap,right-gap,glideBar-gap),
                    new RectF(left,0,right,glideBar),true));
            }
        }
        private boolean showingCandidates(){return glideEnabled()&&(!candidates.isEmpty()||(gliding&&!liveCandidates.isEmpty()));}
        private boolean shortcutModifiers(){
            return held.containsKey(KeyEvent.KEYCODE_CTRL_LEFT)||held.containsKey(KeyEvent.KEYCODE_CTRL_RIGHT)||
                held.containsKey(KeyEvent.KEYCODE_ALT_LEFT)||held.containsKey(KeyEvent.KEYCODE_ALT_RIGHT)||
                held.containsKey(KeyEvent.KEYCODE_META_LEFT)||held.containsKey(KeyEvent.KEYCODE_META_RIGHT);
        }
        void finishComposition(){composer.clear();}
        private void sendLiteral(String text){finishComposition();game.sendOverlayText(text);}
        private void applyComposition(HangulComposer.Edit edit){
            if(edit.erase){sender.send(KeyEvent.KEYCODE_DEL,true);sender.send(KeyEvent.KEYCODE_DEL,false);}
            if(!edit.text.isEmpty()&&!game.sendOverlayText(edit.text))finishComposition();
        }
        private boolean handleTextKey(KeyCell cell,String label){
            if(!directText()||shortcutModifiers())return false;
            if(cell.code==KeyEvent.KEYCODE_DEL&&composer.hasPending()){
                applyComposition(composer.backspace());return true;
            }
            if(!cell.key1)return false;
            if(cell.code==KeyEvent.KEYCODE_SPACE){sendLiteral(" ");return true;}
            if(label.length()!=1)return false;
            if(korean&&HangulComposer.isJamo(label.charAt(0)))applyComposition(composer.append(label.charAt(0)));
            else sendLiteral(label);
            return true;
        }
        private void tapSymbol(KeyCell cell){
            // Generate the same physical key chord as Shift+number, without
            // changing the user's persistent modifier state.
            preview(cell,cell.normal);
            boolean synthetic=!held.containsKey(SHIFT)&&!held.containsKey(KeyEvent.KEYCODE_SHIFT_RIGHT);
            if(synthetic)down(SHIFT);
            down(cell.code);up(cell.code);
            if(synthetic)up(SHIFT);
            releaseToggledModifiers();
        }
        private int cellCode(String s){
            switch(s){case "↑":return KeyEvent.KEYCODE_DPAD_UP;case "←":return KeyEvent.KEYCODE_DPAD_LEFT;
                case "↓":return KeyEvent.KEYCODE_DPAD_DOWN;case "→":return KeyEvent.KEYCODE_DPAD_RIGHT;
                case "한/영":return -2;default:return key(s);}
        }
        // The 10 digits and every letter share the same pitch, on both sides.
        private float numberEdge(int i,boolean right){
            if(!split)return getWidth()*(1.25f+i)/KEYBOARD_UNITS;
            return wideEdge(1.75f+Math.min(10,i)+Math.max(0,i-10)*.75f,right);
        }
        private void row(float y,float h,String[] labels,String[] shifted,float[] weights){
            boolean bottomRow=labels[0].equals("Ctrl");
            if(split){
                switch(labels[0]){
                    case "Esc":weights=new float[]{1.75f,1,1,1,1,1,1,1,1,1,1,.75f,.75f,1.75f};break;
                    case "Tab":weights=new float[]{1.75f,1,1,1,1,1,1,1,1,1,1,.8125f,.8125f,.8125f,.8125f};break;
                    case "Caps":weights=new float[]{2.25f,1,1,1,1,1,1,1,1,1,1,1,1.75f};break;
                    case "Shift":weights=new float[]{2.25f,1,1,1,1,1,1,1,1,1,1,1.375f,1.375f};break;
                    case "Ctrl":weights=new float[]{1.25f,1.25f,1.25f,5.875f,1.25f,1.375f,1.375f,1.375f};break;
                }
            }
            float cut=(labels[0].equals("Esc")||labels[0].equals("Tab"))?NUMBER_CUT:LOWER_CUT;
            float u=0;
            for(int i=0;i<labels.length;i++){
                float end=u+weights[i];
                if(!labels[i].isEmpty()){
                    float top=glideBar+y;
                    if(y==0&&(labels[i].equals("Esc")||labels[i].equals("<-")))top=0;
                    float bottom=glideBar+y+h;
                    if(split&&bottomRow&&i==3){
                        addCell(labels[i],shifted[i],wideEdge(u,false),wideEdge(cut,false)+spaceReach(),top,bottom,h);
                        addCell(labels[i],shifted[i],wideEdge(cut,true)-spaceReach(),wideEdge(end,true),top,bottom,h);
                    }else{
                        float left=split?wideEdge(u,u>=cut):getWidth()*u/KEYBOARD_UNITS;
                        float right=split?wideEdge(end,u>=cut):getWidth()*end/KEYBOARD_UNITS;
                        addCell(labels[i],shifted[i],left,right,top,bottom,h);
                    }
                }
                u=end;
            }
        }
        boolean inGap(float x,float y){
            if(!split||y<0||y>=getHeight())return false;
            float h=(getHeight()-glideBar)/5f;
            float cut=y<glideBar+2*h?NUMBER_CUT:LOWER_CUT;
            float reach=y>=glideBar+4*h?spaceReach():0;
            return x>=wideEdge(cut,false)+reach&&x<wideEdge(cut,true)-reach;
        }
        private void addCell(String label,String shifted,float left,float right,float top,float bottom,float h){
            float gap=Math.min(dp(1),Math.min(getWidth()/KEYBOARD_UNITS,h)*.08f);
            cells.add(new KeyCell(label,shifted,cellCode(label),new RectF(left+gap,top+gap,right-gap,bottom-gap),new RectF(left,top,right,bottom)));
        }
        private String displayedLabel(KeyCell cell){
            boolean shift=held.containsKey(SHIFT)||held.containsKey(KeyEvent.KEYCODE_SHIFT_RIGHT);
            boolean letter=cell.normal.length()==1&&Character.isLetter(cell.normal.charAt(0));
            String label=(letter?(shift^caps):shift)?cell.shifted:cell.normal;
            if(korean&&letter){
                String latin="qwertyuiopasdfghjklzxcvbnm";
                String hangul="ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔㅁㄴㅇㄹㅎㅗㅓㅏㅣㅋㅌㅊㅍㅠㅜㅡ";
                String shiftedHangul="ㅃㅉㄸㄲㅆㅛㅕㅑㅒㅖㅁㄴㅇㄹㅎㅗㅓㅏㅣㅋㅌㅊㅍㅠㅜㅡ";
                int index=latin.indexOf(cell.normal);
                if(index>=0)label=String.valueOf((shift?shiftedHangul:hangul).charAt(index));
            }
            return label;
        }
        @Override protected void onDraw(Canvas c){
            p.setStyle(Paint.Style.FILL);p.setColor(withAlpha(keyboardColor("kb13_bg",0xff1a222d),keyboardAlpha("kb13_bg",prefs.getInt("kb4_bg",217))));
            if(split){
                float band=(getHeight()-glideBar)/5f;
                for(int i=0;i<3;i++){
                    float y0=glideBar+2*i*band,y1=i==2?getHeight():y0+2*band;
                    float cut=i==0?NUMBER_CUT:LOWER_CUT,reach=i==2?spaceReach():0;
                    c.drawRoundRect(0,y0,wideEdge(cut,false)+reach,y1,dp(4),dp(4),p);
                    c.drawRoundRect(wideEdge(cut,true)-reach,y0,getWidth(),y1,dp(4),dp(4),p);
                }
            }else c.drawRoundRect(0,glideBar,getWidth(),getHeight(),dp(6),dp(6),p);
            // Read each color once per frame, not once per key.
            int fallback=prefs.getInt("kb4_keys",233);
            int alpha1=keyboardAlpha("kb13_key1",fallback),alpha2=keyboardAlpha("kb13_key2",fallback);
            int color1=keyboardColor("kb13_key1",0xff414c5a),color2=keyboardColor("kb13_key2",0xff303b49);
            boolean auto=prefs.getBoolean(KB_TEXT_AUTO,true),ignore=prefs.getBoolean(KB_TEXT_IGNORE_ALPHA,false);
            int textRgb=keyboardColor(KB_TEXT,Color.WHITE),textAlpha=keyboardAlpha(KB_TEXT,255);
            float textSize=android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,Math.max(6,Math.min(48,prefs.getInt(KB_TEXT_SIZE,16))),game.getResources().getDisplayMetrics());
            p.setTypeface(prefs.getBoolean(KB_TEXT_BOLD,false)?android.graphics.Typeface.DEFAULT_BOLD:android.graphics.Typeface.DEFAULT);
            float heightLimit=prefs.contains(KB_TEXT_SIZE)?.75f:.46f;
            boolean keyOutline=prefs.getBoolean(KB_KEY_OUTLINE+"_enabled",false);
            int keyOutlineColor=withAlpha(keyboardColor(KB_KEY_OUTLINE,Color.WHITE),keyboardAlpha(KB_KEY_OUTLINE,255));
            float keyOutlineWidth=dp(Math.max(1,Math.min(12,prefs.getInt(KB_KEY_OUTLINE+"_width",1))));
            for(KeyCell cell:cells){
                if(cell.symbol&&showingCandidates())continue;
                int alpha=cell.key1?alpha1:alpha2;
                int color=held.containsKey(cell.code)||textFingers.containsValue(cell.code)||(cell.code==KeyEvent.KEYCODE_CAPS_LOCK&&caps)?0xff527cab:(cell.key1?color1:color2);
                p.setColor(withAlpha(color,alpha));c.drawRoundRect(cell.box,dp(3),dp(3),p);
                if(keyOutline)drawKeyboardOutline(c,cell.box.left,cell.box.top,cell.box.right,cell.box.bottom,dp(3),keyOutlineWidth,keyOutlineColor);
                String label=displayedLabel(cell);
                int lum=(Color.red(color)*299+Color.green(color)*587+Color.blue(color)*114)/1000;
                p.setColor(withAlpha(auto?(lum>160?Color.BLACK:Color.WHITE):textRgb,combinedAlpha(textAlpha,alpha,ignore)));p.setTextAlign(Paint.Align.CENTER);
                p.setTextSize(Math.max(1,Math.min(textSize,cell.box.height()*heightLimit)));
                float measured=p.measureText(label);
                float available=cell.box.width()*.92f;
                if(measured>available&&measured>0)p.setTextSize(Math.max(1,p.getTextSize()*available/measured));
                c.drawText(label,cell.box.centerX(),cell.box.centerY()-(p.ascent()+p.descent())/2,p);
            }
            drawGlide(c);
            if(prefs.getBoolean(KB_FRAME+"_enabled",false)){
                drawKeyboardOutline(c,0,0,getWidth(),getHeight(),dp(6),dp(Math.max(1,Math.min(12,prefs.getInt(KB_FRAME+"_width",1)))),withAlpha(keyboardColor(KB_FRAME,Color.WHITE),keyboardAlpha(KB_FRAME,255)));
            }
            float g=grip();p.setColor(0xffaebbc8);p.setStrokeWidth(dp(2));p.setStyle(Paint.Style.STROKE);
            float tg=Math.min(g,Math.min(stripStart(),glideBar>0?glideBar:getHeight()/5f));
            c.drawLine(tg*.25f,tg*.8f,tg*.25f,tg*.25f,p);c.drawLine(tg*.25f,tg*.25f,tg*.8f,tg*.25f,p);
            float w=getWidth(),h=getHeight();if(tl>=0||resizing){c.drawLine(w-g*.25f,h-g*.8f,w-g*.25f,h-g*.25f,p);c.drawLine(w-g*.25f,h-g*.25f,w-g*.8f,h-g*.25f,p);}
            p.setStyle(Paint.Style.FILL);
        }
        private void drawKeyboardOutline(Canvas c,float left,float top,float right,float bottom,float radius,float width,int color){
            float stroke=Math.min(width,Math.min(right-left,bottom-top)/2f);
            if(stroke<=0)return;
            float inset=stroke/2f,corner=Math.max(0,radius-inset);
            p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(stroke);
            c.drawRoundRect(left+inset,top+inset,right-inset,bottom-inset,corner,corner,p);
            p.setStyle(Paint.Style.FILL);
        }
        private float px(MotionEvent e,int i){int[] loc=new int[2];layer.getLocationOnScreen(loc);return e.getRawX()-e.getX(0)+e.getX(i)-loc[0];}
        private float py(MotionEvent e,int i){int[] loc=new int[2];layer.getLocationOnScreen(loc);return e.getRawY()-e.getY(0)+e.getY(i)-loc[1];}
        private KeyCell hit(float x,float y){for(KeyCell cell:cells)if((!cell.symbol||!showingCandidates())&&cell.hitBox.contains(x,y))return cell;return null;}
        private boolean glideEnabled(){return !korean&&prefs.getBoolean("kb13_glide_enabled",false);}
        private boolean glideLetter(KeyCell c){return c!=null&&c.normal.length()==1&&c.normal.charAt(0)>='a'&&c.normal.charAt(0)<='z';}
        private boolean glideAllowed(KeyCell c){return glideEnabled()&&glideLetter(c)&&held.isEmpty()&&!caps;}
        private boolean inGlideStrip(float x,float y){return glideBar>0&&(!split||x<halfWidth||x>=rightStart)&&x>=stripStart()&&x<stripEnd()&&y>=0&&y<glideBar;}
        boolean isCandidatePoint(float x,float y){return glideEnabled()&&glidePointer<0&&!candidates.isEmpty()&&inGlideStrip(x,y);}
        private float candidateEdge(int i,boolean right){
            if(!split)return stripStart()+i*(stripEnd()-stripStart())/4f;
            return right?rightStart+(i-2)*(stripEnd()-rightStart)/2f:stripStart()+i*(halfWidth-stripStart())/2f;
        }
        private int candidateAt(float x){
            for(int i=0;i<4;i++)if(x>=candidateEdge(i,i>=2)&&x<candidateEdge(i+1,i>=2))return i;
            return -1;
        }
        void invalidateCorrection(){if(!candidates.isEmpty()||glideCommitted){candidates.clear();committedGlide="";glideCommitted=false;invalidate();}}
        private void resetGlide(){
            glideGeneration++;liveHandler.removeCallbacks(liveTick);liveCandidates.clear();
            liveLastSize=0;liveLastRequest=0;
            glidePointer=-1;glideStart=null;gliding=false;glidePath.clear();candidatePointer=-1;candidateIndex=-1;
        }
        private void addGlidePoint(float x,float y,long time){
            if(glidePath.size()>=4096)return;
            glidePath.add(new GlideEngine.Point(x,y,Math.max(0,time-glideTime)));
            if(glidePath.size()>1&&glideStart!=null){
                KeyCell next=hit(x,y);
                if((next!=null&&glideLetter(next)&&next!=glideStart)||Math.hypot(x-glidePath.get(0).x,y-glidePath.get(0).y)>Math.max(dp(8),glideStart.box.width()*.65f))gliding=true;
            }
        }
        private final class GlideSnapshot {
            final float[] cx=new float[26],cy=new float[26];
            final ArrayList<GlideEngine.Point> path=new ArrayList<>();
            final boolean english=prefs.getBoolean("kb13_glide_english",true),code=prefs.getBoolean("kb13_glide_code",true);
            final String custom=prefs.getString("glide_custom_words","");
            GlideSnapshot(){
            float left=Float.MAX_VALUE,top=Float.MAX_VALUE,right=0,bottom=0;
            for(KeyCell k:cells)if(glideLetter(k)){left=Math.min(left,k.hitBox.left);right=Math.max(right,k.hitBox.right);top=Math.min(top,k.hitBox.top);bottom=Math.max(bottom,k.hitBox.bottom);}
            for(KeyCell k:cells)if(glideLetter(k)){int n=k.normal.charAt(0)-'a';cx[n]=(k.hitBox.centerX()-left)/Math.max(1,right-left);cy[n]=(k.hitBox.centerY()-top)/Math.max(1,bottom-top);}
            for(GlideEngine.Point p:glidePath)path.add(new GlideEngine.Point(clamp((p.x-left)/Math.max(1,right-left),0,1),clamp((p.y-top)/Math.max(1,bottom-top),0,1),p.t));
            }
            java.util.List<String> recognize(boolean partial)throws java.io.IOException{
                return glideEngine.recognize(path,cx,cy,english,code,custom,partial);
            }
        }
        private void maybePreview(){
            liveHandler.removeCallbacks(liveTick);
            if(!gliding||glidePointer<0||!glideEnabled()||!prefs.getBoolean("kb13_glide_live",true))return;
            if(liveBusy||glidePath.size()<=liveLastSize)return;
            long now=android.os.SystemClock.uptimeMillis();
            long delay=LIVE_INTERVAL_MS-(now-liveLastRequest);
            if(liveLastRequest!=0&&delay>0){liveHandler.postDelayed(liveTick,delay);return;}
            final long generation=glideGeneration;
            final GlideSnapshot snapshot=new GlideSnapshot();
            liveLastSize=glidePath.size();liveLastRequest=now;liveBusy=true;
            liveWorker.execute(()->{
                java.util.List<String> result=java.util.Collections.emptyList();
                boolean ok=true;
                try{result=snapshot.recognize(true);}
                catch(Exception|LinkageError ex){ok=false;android.util.Log.w("MoonMapGlide","Partial glide recognition failed",ex);}
                final java.util.List<String> words=result;
                final boolean success=ok;
                liveHandler.post(()->{
                    liveBusy=false;
                    if(generation==glideGeneration&&gliding&&glidePointer>=0&&glideEnabled()){
                        if(success){liveCandidates.clear();liveCandidates.addAll(words);invalidate();}
                        else {liveLastSize=4096;}
                    }
                    maybePreview();
                });
            });
        }
        private void finishGlide(){
            if(!gliding){if(glideStart!=null){String label=displayedLabel(glideStart);preview(glideStart,label);if(!handleTextKey(glideStart,label)){down(glideStart.code);up(glideStart.code);}releaseToggledModifiers();}resetGlide();return;}
            GlideSnapshot snapshot=new GlideSnapshot();
            resetGlide();invalidateCorrection();
            try{
                // Final recognition stays ordered with remote key events.
                // Any in-flight preview is serialized by GlideEngine and ignored on return.
                candidates.addAll(snapshot.recognize(false));
                if(!candidates.isEmpty()&&prefs.getBoolean("kb13_glide_auto",true))chooseCandidate(0);
                if(candidates.isEmpty())Toast.makeText(game,tr("No glide match"),Toast.LENGTH_SHORT).show();
            }catch(Exception|LinkageError ex){android.util.Log.e("MoonMapGlide","Glide initialization / recognition failed",ex);Toast.makeText(game,tr("Glide engine unavailable"),Toast.LENGTH_SHORT).show();}
            invalidate();
        }
        private void chooseCandidate(int index){
            finishComposition();
            if(index<0||index>=candidates.size()||!held.isEmpty())return;
            String next=candidates.get(index)+(prefs.getBoolean("kb13_glide_space",false)?" ":"");
            if(next.equals(committedGlide)&&glideCommitted)return;
            if(glideCommitted){
                // Keep local alternatives during our own backspace operations.
                ArrayList<String> saved=new ArrayList<>(candidates);
                int count=committedGlide.codePointCount(0,committedGlide.length());
                for(int i=0;i<count;i++){down(KeyEvent.KEYCODE_DEL);up(KeyEvent.KEYCODE_DEL);}
                candidates.addAll(saved);
            }
            glideCommitted=game.sendOverlayText(next);committedGlide=glideCommitted?next:"";invalidate();
        }
        private void drawGlide(Canvas c){
            if(glideBar>0&&showingCandidates()){
                p.setStyle(Paint.Style.FILL);p.setColor(0xff222c39);
                c.drawRoundRect(stripStart(),0,split?halfWidth:stripEnd(),glideBar,dp(4),dp(4),p);
                if(split)c.drawRoundRect(rightStart,0,stripEnd(),glideBar,dp(4),dp(4),p);
                p.setTextAlign(Paint.Align.CENTER);p.setTypeface(android.graphics.Typeface.DEFAULT);p.setTextSize(Math.min(dp(14),glideBar*.53f));
                boolean partial=gliding&&glidePointer>=0&&!liveCandidates.isEmpty();
                ArrayList<String> visible=partial?liveCandidates:candidates;
                for(int i=0;i<Math.min(4,visible.size());i++){
                    float start=candidateEdge(i,i>=2),w=candidateEdge(i+1,i>=2)-start;
                    String word=visible.get(i);boolean chosen=!partial&&glideCommitted&&committedGlide.equals(word+(prefs.getBoolean("kb13_glide_space",false)?" ":""));
                    if(chosen){p.setColor(0xff375579);c.drawRect(start,0,start+w,glideBar,p);}
                    p.setColor(partial?0xffd3dfeb:Color.WHITE);p.setTextSize(Math.min(dp(14),glideBar*.53f));
                    float m=p.measureText(word);if(m>w-dp(4))p.setTextSize(Math.max(1,p.getTextSize()*(w-dp(4))/m));
                    c.drawText(word,start+.5f*w,glideBar/2-(p.ascent()+p.descent())/2,p);
                }
            }
            if(gliding&&glidePath.size()>1){
                Path path=new Path();path.moveTo(glidePath.get(0).x,glidePath.get(0).y);
                for(int i=1;i<glidePath.size();i++)path.lineTo(glidePath.get(i).x,glidePath.get(i).y);
                p.setColor(0xff63baff);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(3));p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);c.drawPath(path,p);p.setStyle(Paint.Style.FILL);
            }
        }
        private boolean isWasd(int key){return key==KeyEvent.KEYCODE_W||key==KeyEvent.KEYCODE_A||key==KeyEvent.KEYCODE_S||key==KeyEvent.KEYCODE_D;}
        private int dragGroup(int key){
            if(!directText()&&prefs.getBoolean("kb13_drag_wasd",false)&&isWasd(key))return 1;
            if(prefs.getBoolean("kb13_drag_arrows",false)&&(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_RIGHT))return 2;
            return 0;
        }
        private void updateDragKeys(MotionEvent e){
            if(dragGroups.isEmpty())return;
            boolean changed=false;
            for(java.util.Map.Entry<Integer,Integer> entry:dragGroups.entrySet()){
                int id=entry.getKey(),index=e.findPointerIndex(id);if(index<0)continue;
                KeyCell cell=hit(e.getX(index),e.getY(index));int next=cell!=null&&dragGroup(cell.code)==entry.getValue()?cell.code:0;
                int old=fingers.getOrDefault(id,0);if(next==old)continue;
                changed=true;
                if(old!=0){up(old);fingers.remove(id);}
                if(next!=0){down(next);fingers.put(id,next);}
            }
            if(changed)invalidate();
        }
        private void startResize(MotionEvent e){
            if(tl<0||br<0||resizing)return;
            int a=e.findPointerIndex(tl),b=e.findPointerIndex(br);if(a<0||b<0)return;
            for(int k:new ArrayList<>(fingers.values()))up(k);fingers.clear();dragGroups.clear();modifierReleasePointers.clear();
            textFingers.clear();finishComposition();resizing=true;cornerMoved=true;drag=-1;
            ax=px(e,a);ay=py(e,a);bx=px(e,b);by=py(e,b);
            sx=getX();sy=getY();ex=sx+getWidth();ey=sy+getHeight();
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            int action=e.getActionMasked(),i=e.getActionIndex(),id=e.getPointerId(i);
            if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_POINTER_DOWN){
                float x=e.getX(i),y=e.getY(i),g=grip();
                if(isCandidatePoint(x,y)){candidatePointer=id;candidateIndex=candidateAt(x);return true;}
                if(glidePointer>=0&&!liveCandidates.isEmpty()&&inGlideStrip(x,y))return true;
                if(glidePointer>=0){resetGlide();invalidate();}
                KeyCell start=hit(x,y);
                boolean resizeGrip=tl>=0&&br<0&&start!=null&&start.code==KeyEvent.KEYCODE_DPAD_RIGHT;
                boolean corner=topGrip(x,y)||resizeGrip;
                if(action==MotionEvent.ACTION_DOWN&&!corner&&!resizing&&drag<0&&glideAllowed(start)){
                    resetGlide();glidePointer=id;glideStart=start;glideTime=e.getEventTime();addGlidePoint(x,y,glideTime);invalidate();return true;
                }
                if(topGrip(x,y)&&tl<0){
                    finishComposition();tl=id;cornerMoved=false;
                    if(br<0){drag=id;dx=px(e,i);dy=py(e,i);ox=getX();oy=getY();}
                }
                else if(resizeGrip){br=id;}
                else if(!resizing&&drag<0){
                    KeyCell cell=hit(x,y);
                    if(cell!=null){int k=cell.code;String label=displayedLabel(cell);
                        if(cell.symbol){if(directText()&&!shortcutModifiers()){sendLiteral(cell.normal);preview(cell,cell.normal);textFingers.put(id,cell.code);modifierReleasePointers.add(id);}else tapSymbol(cell);invalidate();return true;}
                        preview(cell,label);
                        if(toggleModifier(k))toggleLock(k);
                        else if(k==-2){
                            finishComposition();korean=!korean;layoutKeys();
                            if(!directText()){
                                if(prefs.getBoolean("koreanWinSpace",false)){
                                    down(KeyEvent.KEYCODE_META_LEFT);down(KeyEvent.KEYCODE_SPACE);up(KeyEvent.KEYCODE_SPACE);up(KeyEvent.KEYCODE_META_LEFT);
                                }else{down(KeyEvent.KEYCODE_ALT_RIGHT);up(KeyEvent.KEYCODE_ALT_RIGHT);}
                            }
                        }
                        else if(k>0){
                            if(directText()&&k==KeyEvent.KEYCODE_CAPS_LOCK){caps=!caps;finishComposition();}
                            else if(handleTextKey(cell,label)){textFingers.put(id,k);modifierReleasePointers.add(id);}
                            else{
                                if(k==KeyEvent.KEYCODE_CAPS_LOCK)caps=!caps;
                                else modifierReleasePointers.add(id);
                                down(k);fingers.put(id,k);int group=dragGroup(k);if(group!=0)dragGroups.put(id,group);
                            }
                        }
                    }
                }
                startResize(e);invalidate();return true;
            }
            if(action==MotionEvent.ACTION_MOVE){
                if(glidePointer>=0){int j=e.findPointerIndex(glidePointer);if(j>=0){
                    for(int h=0;h<e.getHistorySize();h++)addGlidePoint(e.getHistoricalX(j,h),e.getHistoricalY(j,h),e.getHistoricalEventTime(h));
                    addGlidePoint(e.getX(j),e.getY(j),e.getEventTime());maybePreview();invalidate();}return true;}
                if(resizing){
                    int a=e.findPointerIndex(tl),b=e.findPointerIndex(br);
                    if(a>=0&&b>=0){
                        float minW=Math.min(dp(260),layer.getWidth()),minH=minimumHeight(layer.getHeight());
                        float left=clamp(sx+px(e,a)-ax,0,layer.getWidth()-minW);
                        float top=clamp(sy+py(e,a)-ay,0,layer.getHeight()-minH);
                        float right=clamp(ex+px(e,b)-bx,left+minW,layer.getWidth());
                        float bottom=clamp(ey+py(e,b)-by,top+minH,layer.getHeight());
                        rect(left,top,right-left,bottom-top);
                    }
                }else if(drag>=0){int d=e.findPointerIndex(drag);if(d>=0){float mx=px(e,d)-dx,my=py(e,d)-dy;if(Math.abs(mx)+Math.abs(my)>dp(4))cornerMoved=true;if(cornerMoved)move(this,ox+mx,oy+my);}}
                if(!resizing&&drag<0)updateDragKeys(e);
                return true;
            }
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP){
                if(id==candidatePointer){int n=candidateIndex;candidatePointer=-1;candidateIndex=-1;if(isCandidatePoint(e.getX(i),e.getY(i))&&candidateAt(e.getX(i))==n)chooseCandidate(n);return true;}
                if(id==glidePointer){addGlidePoint(e.getX(i),e.getY(i),e.getEventTime());finishGlide();invalidate();return true;}
                textFingers.remove(id);dragGroups.remove(id);Integer k=fingers.remove(id);if(k!=null)up(k);
                boolean consumeModifiers=modifierReleasePointers.remove(id);
                if(id==tl&&!cornerMoved&&!resizing){down(KeyEvent.KEYCODE_ESCAPE);up(KeyEvent.KEYCODE_ESCAPE);consumeModifiers=true;}
                if(consumeModifiers)releaseToggledModifiers();
                if(id==drag){drag=-1;if(cornerMoved)saveRect();}
                if(id==tl||id==br){if(resizing)saveRect();resizing=false;if(id==tl){tl=-1;br=-1;}if(id==br)br=-1;
                    if(tl>=0){int a=e.findPointerIndex(tl);if(a>=0){drag=tl;dx=px(e,a);dy=py(e,a);ox=getX();oy=getY();}}}
                invalidate();return true;
            }
            if(action==MotionEvent.ACTION_CANCEL){
                for(int k:new ArrayList<>(fingers.values()))up(k);saveRect();cancelPointers();invalidate();return true;
            }
            return true;
        }
    }
}
