package com.limelight;

import java.util.HashMap;
import static android.view.KeyEvent.*;

final class Keys {
    private static final HashMap<Integer,Integer> codes=new HashMap<>();
    static void put(int first,int... keys){
        for(int k:keys) codes.put(k,first++);
    }
    static {
        for(int i=0;i<26;i++) put(4+i,KEYCODE_A+i);
        for(int i=0;i<9;i++){
            put(30+i,KEYCODE_1+i);
            put(89+i,KEYCODE_NUMPAD_1+i);
        }
        put(39,KEYCODE_0,KEYCODE_ENTER,KEYCODE_ESCAPE,KEYCODE_DEL,KEYCODE_TAB,KEYCODE_SPACE,
            KEYCODE_MINUS,KEYCODE_EQUALS,KEYCODE_LEFT_BRACKET,KEYCODE_RIGHT_BRACKET,KEYCODE_BACKSLASH);
        put(51,KEYCODE_SEMICOLON,KEYCODE_APOSTROPHE,KEYCODE_GRAVE,KEYCODE_COMMA,
            KEYCODE_PERIOD,KEYCODE_SLASH,KEYCODE_CAPS_LOCK);
        for(int i=0;i<12;i++){
            put(58+i,KEYCODE_F1+i);
            put(104+i,1013+i);
        }
        put(70,KEYCODE_SYSRQ,KEYCODE_SCROLL_LOCK,KEYCODE_BREAK,KEYCODE_INSERT,KEYCODE_MOVE_HOME,
            KEYCODE_PAGE_UP,KEYCODE_FORWARD_DEL,KEYCODE_MOVE_END,KEYCODE_PAGE_DOWN,KEYCODE_DPAD_RIGHT,
            KEYCODE_DPAD_LEFT,KEYCODE_DPAD_DOWN,KEYCODE_DPAD_UP,KEYCODE_NUM_LOCK,KEYCODE_NUMPAD_DIVIDE,
            KEYCODE_NUMPAD_MULTIPLY,KEYCODE_NUMPAD_SUBTRACT,KEYCODE_NUMPAD_ADD,KEYCODE_NUMPAD_ENTER);
        put(98,KEYCODE_NUMPAD_0,KEYCODE_NUMPAD_DOT);
        put(101,KEYCODE_MENU);
        put(156,KEYCODE_CLEAR);
        put(224,KEYCODE_CTRL_LEFT,KEYCODE_SHIFT_LEFT,KEYCODE_ALT_LEFT,KEYCODE_META_LEFT,
            KEYCODE_CTRL_RIGHT,KEYCODE_SHIFT_RIGHT,KEYCODE_ALT_RIGHT,KEYCODE_META_RIGHT);
    }
    static int usage(int key){return codes.getOrDefault(key,0);}
}