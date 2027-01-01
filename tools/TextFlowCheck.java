package com.bubbleanyway.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.ToIntBiFunction;

/** Headless invariants. Width oracle is synthetic; in-game acceptance additionally uses real faces. */
final class TextFlowCheck {
    record Span(String text,int scale) {}
    static final ToIntBiFunction<Span,String> metric=(p,s)->p.scale*s.codePointCount(0,s.length());
    static void check(boolean b) { if (!b) throw new AssertionError(); }
    static List<String> lines(List<Span> data,int w) {
        var out=new ArrayList<String>();
        for(var line:BubbleTextFlow.wrap(data,Span::text,metric,w)){
            var s=new StringBuilder();int width=0;
            for(var piece:line){check(data.contains(piece.part()));s.append(piece.text());width+=metric.applyAsInt(piece.part(),piece.text());}
            String str=s.toString();
            check(width<=w || str.codePointCount(0,str.length())==1);
            for(int i=0;i<str.length();){int cp=str.codePointAt(i);check(cp<0xd800 || cp>0xdfff);i+=Character.charCount(cp);}
            out.add(str);
        }
        return out;
    }
    public static void main(String[] args){
        check(lines(List.of(new Span("a\r",1),new Span("\n\nb\n",2)),100).equals(List.of("a","","b","")));
        check(lines(List.of(new Span("\n",1)),100).equals(List.of("","")));
        check(lines(List.of(new Span("A B C",1)),3).equals(List.of("A B","C")));
        check(lines(List.of(new Span("hello ",1),new Span("WORLD",1)),6).equals(List.of("hello","WORLD")));
        check(lines(List.of(new Span("苹果",1),new Span("已收集。",1)),3).equals(List.of("苹果已","收集。")));
        check(lines(List.of(new Span("🙂🙂🙂",1)),1).equals(List.of("🙂","🙂","🙂")));
        check(lines(List.of(new Span("alpha\u2028beta\u0085gamma",1)),100).equals(List.of("alpha","beta","gamma")));
        check(lines(List.of(new Span("one\\ntwo",1)),100).equals(List.of("one\\ntwo")));
        for (boolean requested : new boolean[]{true,false}) {
            check(!BubbleTextFlow.drawBold(true,requested));
            check(BubbleTextFlow.drawBold(false,requested)==requested);
            check(!BubbleTextFlow.drawShadow(true,requested));
            check(BubbleTextFlow.drawShadow(false,requested)==requested);
            for (boolean underline : new boolean[]{true,false}) {
                int themed = BubbleTextFlow.inkHeight(9,1f,
                        BubbleTextFlow.drawShadow(true,requested) || underline);
                check(themed==9+(underline?1:0));
            }
        }
        Random r=new Random(31);
        String[] words={"收","集","物","品","🙂","x","10%"," "," ","AB","  "};
        for(int n=0;n<12000;n++){
            var data=new ArrayList<Span>();var original=new StringBuilder();
            for(int j=0,m=1+r.nextInt(30);j<m;j++){String s=words[r.nextInt(words.length)];data.add(new Span(s,1+r.nextInt(3)));original.append(s);}
            var wordsAfter=String.join("",lines(data,1+r.nextInt(50)));
            check(wordsAfter.replace(" ","").equals(original.toString().replace(" ","")));
        }
        for(int fh:new int[]{8,9,13,16})for(float sc:new float[]{.5f,.75f,1f,1.5f,2f,4f})
            for(int configured=0;configured<=12;configured++)for(int author:new int[]{0,2,4,32}){
                check(BubbleTextFlow.inkHeight(fh,sc,true)>=(fh+1)*sc);
                int gap=BubbleTextFlow.gap(configured,author,sc);
                check(gap>=author && gap>=configured*sc);
            }
        System.out.println("Text flow OK: explicit/CRLF, styled spans, CJK/English, supplementary glyphs, whitespace, 12,000 seeded fuzz cases, scaled line metrics.");
    }
}
