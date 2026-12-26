package com.limelight;

/** Two-set Hangul composition. Only the last visible character stays editable.
 *  An Edit replaces that one character, if present, and emits new committed
 *  text plus the new pending character. No host IME state is required. */
final class HangulComposer {
    private static final String INITIAL="ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String MEDIAL="ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ";
    private static final String FINAL=" ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ";
    private int l=-1,v=-1,t=0;

    static final class Edit {
        final boolean erase;
        final String text;
        Edit(boolean erase,String text){this.erase=erase;this.text=text;}
    }
    static boolean isJamo(char c){return INITIAL.indexOf(c)>=0||MEDIAL.indexOf(c)>=0;}
    boolean hasPending(){return l>=0||v>=0;}
    void clear(){l=v=-1;t=0;}
    private String visible(){
        if(l>=0&&v>=0)return String.valueOf((char)(0xac00+(l*21+v)*28+t));
        if(l>=0)return String.valueOf(INITIAL.charAt(l));
        if(v>=0)return String.valueOf(MEDIAL.charAt(v));
        return "";
    }
    private static final String[] MEDIAL_PAIRS={"ㅗㅏㅘ","ㅗㅐㅙ","ㅗㅣㅚ","ㅜㅓㅝ","ㅜㅔㅞ","ㅜㅣㅟ","ㅡㅣㅢ","ㅘㅣㅙ","ㅝㅣㅞ"};
    private static final String[] FINAL_PAIRS={"ㄱㅅㄳ","ㄴㅈㄵ","ㄴㅎㄶ","ㄹㄱㄺ","ㄹㅁㄻ","ㄹㅂㄼ","ㄹㅅㄽ","ㄹㅌㄾ","ㄹㅍㄿ","ㄹㅎㅀ","ㅂㅅㅄ"};
    private static char combine(String[] pairs,char a,char b){
        for(String p:pairs)if(p.charAt(0)==a&&p.charAt(1)==b)return p.charAt(2);
        return 0;
    }
    private static String split(String[] pairs,char c){
        for(String p:pairs)if(p.charAt(2)==c)return p.substring(0,2);
        return null;
    }
    Edit append(char c){
        boolean erase=hasPending();
        String committed="";
        int vowel=MEDIAL.indexOf(c),onset=INITIAL.indexOf(c);
        if(vowel>=0){
            if(v<0){v=vowel;}
            else if(t==0){
                int combined=MEDIAL.indexOf(combine(MEDIAL_PAIRS,MEDIAL.charAt(v),c));
                if(combined>=0)v=combined;
                else{committed=visible();clear();v=vowel;}
            }else{
                char last=FINAL.charAt(t);
                String pair=split(FINAL_PAIRS,last);
                // Compound finals split into two; Shift doubles are one jamo.
                char next=pair==null?last:pair.charAt(1);
                t=pair==null?0:FINAL.indexOf(pair.charAt(0));
                committed=visible();clear();l=INITIAL.indexOf(next);v=vowel;
            }
        }else if(onset>=0){
            int tail=FINAL.indexOf(c);
            if(l>=0&&v>=0&&t==0&&tail>0){t=tail;}
            else if(l>=0&&v>=0&&t>0){
                int combined=FINAL.indexOf(combine(FINAL_PAIRS,FINAL.charAt(t),c));
                if(combined>0)t=combined;
                else{committed=visible();clear();l=onset;}
            }else{
                committed=visible();clear();l=onset;
            }
        }else{
            committed=visible()+c;clear();
        }
        return new Edit(erase,committed+visible());
    }
    Edit backspace(){
        if(!hasPending())return new Edit(false,"");
        if(t>0){
            char current=FINAL.charAt(t);String pair=split(FINAL_PAIRS,current);
            t=pair==null?0:FINAL.indexOf(pair.charAt(0));
        }else if(v>=0){
            String pair=split(MEDIAL_PAIRS,MEDIAL.charAt(v));
            v=pair==null?-1:MEDIAL.indexOf(pair.charAt(0));
        }else l=-1;
        return new Edit(true,visible());
    }
}
