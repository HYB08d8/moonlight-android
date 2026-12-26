package com.limelight;
final class HangulComposerTest {
    private static String apply(String text,HangulComposer.Edit edit){
        if(edit.erase){if(text.isEmpty())throw new AssertionError("bad deletion");text=text.substring(0,text.length()-1);}
        return text+edit.text;
    }
    private static void test(String input,String expected){
        HangulComposer c=new HangulComposer();String actual="";
        for(char j:input.toCharArray())actual=apply(actual,j=='<'?c.backspace():c.append(j));
        if(!expected.equals(actual))throw new AssertionError(input+" expected "+expected+" got "+actual);
    }
    public static void main(String[] args){
        test("ㅎㅏㄴㄱㅡㄹ","한글");
        test("ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ","안녕하세요");
        test("ㄱㅏㅂㅅㅇㅣ","값이");
        test("ㅇㅣㄹㄱㅓ","일거");
        test("ㅇㅣㄹㄱㅇㅓ","읽어");
        test("ㄱㅗㅏ","과");
        test("ㄱㅗㅐㄴㅊㅏㄴㅎㅇㅏ","괜찮아");
        test("ㅇㅣㅆㅇㅓㅇㅛ","있어요");
        test("ㄲㅏㄲㅇㅏ","깎아");
        test("ㄱㅏㄱㅏ","가가");
        test("ㄱㅏㅂㅅ<","갑");
        test("ㄱㅗㅏ<","고");
        test("ㅎㅏㄴ<<","ㅎ");
        test("ㅎㅏㄴ<<<","");
        test("ㅗㅏ","ㅘ");
        test("ㄱㄴ","ㄱㄴ");
        System.out.println("16 Hangul composition checks passed");
    }
}
