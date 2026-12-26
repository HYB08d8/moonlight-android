package com.limelight;

/** Standalone checks for labels shared by the button and keyboard dialogs. */
final class RemoteInputStringsTest {
    private static void expect(String english,String korean){
        String actual=RemoteInputStrings.ko(english);
        if(!korean.equals(actual))throw new AssertionError(english+": "+actual);
    }
    public static void main(String[] args){
        expect("Ignore button opacity","버튼 투명도 무시");
        expect("On: only the text transparency setting applies. Off: text also fades with the button background.",
               "켜면 글자 투명도만 적용됩니다. 끄면 버튼 배경이 투명해질수록 글자도 함께 투명해집니다.");
        expect("Button alpha","버튼 투명도");
        expect("Outline alpha","테두리 투명도");
        expect("Override global button alpha","독립 버튼 투명도");
        expect("Override global outline alpha","독립 테두리 투명도");
        expect("Bold","굵게");
        expect("Direct text input (local Hangul composition)","텍스트 직접 입력");
        expect("Glide typing — Powered by FUTO Swipe","글라이드 입력 (FUTO Swipe 기반)");
        expect("Settings language: English","설정 언어: English");
        expect("Ctrl+C","Ctrl+C");
        System.out.println("11 settings translation checks passed");
    }
}
