package com.bubbleanyway.client;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.ToIntBiFunction;

/** Wrap translated, styled spans as one paragraph. Only called on layout cache misses.
 * Coordinates are UTF-16 offsets; we only cut at grapheme boundaries, preferably Unicode
 * line break opportunities. CRLF counts as one hard break even across two style spans. */
final class BubbleTextFlow {
    record Piece<P>(P part, String text) {}
    private record Span<P>(P part, int start, int end) {}
    private BubbleTextFlow() {}

    // Sightplane owns typography for the entire surface, including custom controls.
    // Native bubbles keep their authored drop-shadow preference.
    static boolean drawShadow(boolean sightplaneSurface, boolean requested) {
        return !sightplaneSurface && requested;
    }

    // Vanilla bold draws a second offset glyph. Keep authors' emphasis off the
    // Sightplane surface only, before both width measurement and drawing.
    static boolean drawBold(boolean sightplaneSurface, boolean requested) {
        return !sightplaneSurface && requested;
    }

    static <P> List<List<Piece<P>>> wrap(List<P> parts, Function<P, String> textOf,
                                        ToIntBiFunction<P, String> measure, int maxWidth) {
        var text = new StringBuilder();
        var spans = new ArrayList<Span<P>>();
        for (P part : parts) {
            String s = textOf.apply(part);
            if (s == null || s.isEmpty()) continue;
            int a = text.length();
            text.append(s);
            spans.add(new Span<>(part, a, text.length()));
        }
        String s = text.toString();
        int[] chars = breaks(s, BreakIterator.getCharacterInstance(Locale.ROOT));
        int[] words = breaks(s, BreakIterator.getLineInstance(Locale.ROOT));
        var lines = new ArrayList<List<Piece<P>>>();
        int p = 0;
        for (int i = 0; ; i++) {
            int ch = i < s.length() ? s.charAt(i) : -1;
            if (ch >= 0 && ch != '\n' && ch != '\r' && ch != 11 && ch != 12
                    && ch != 0x85 && ch != 0x2028 && ch != 0x2029) continue;
            if (p == i) lines.add(List.of());
            while (p < i) {
                int from = lowerBound(chars, p), stop = lowerBound(chars, i);
                // Bound trial measurements to the likely visible prefix, not the entire suffix.
                int lo = from, hi = Math.min(from + 1, stop);
                while (hi < stop && width(spans, s, p, chars[hi], measure) <= maxWidth) {
                    lo = hi; hi = (int)Math.min(stop, (long)from + (hi - from) * 2L);
                }
                while (lo < hi) {
                    int mid = lo + (hi - lo + 1) / 2;
                    if (width(spans, s, p, chars[mid], measure) <= maxWidth) lo = mid;
                    else hi = mid - 1;
                }
                int end = Math.min(i, chars[Math.min(stop, Math.max(from + 1, lo))]);
                int next = end;
                if (end < i) {
                    int w = Arrays.binarySearch(words, end);
                    if (w < 0) w = -w - 2;
                    if (!softSpace(s.charAt(end)) && w >= 0 && words[w] > p) end = words[w];
                    next = end;
                    while (end > p && softSpace(s.charAt(end - 1))) end--;
                    while (next < i && softSpace(s.charAt(next))) next++;
                }
                if (end > p) lines.add(pieces(spans, s, p, end));
                else if (next == i) lines.add(List.of());
                p = next;
            }
            if (ch < 0) break;
            if (ch == '\r' && i+1 < s.length() && s.charAt(i+1) == '\n') i++;
            p = i+1;
        }
        return lines;
    }

    private static boolean softSpace(char c) { return c == ' ' || c == '\t' || c == '\u3000'; }
    private static int lowerBound(int[] a, int v) {
        int i = Arrays.binarySearch(a, v); return i < 0 ? -i - 1 : i;
    }
    private static int[] breaks(String s, BreakIterator it) {
        it.setText(s);
        int[] a = new int[Math.min(128, s.length()+1)];
        int n = 0;
        for (int k=it.first(); k!=BreakIterator.DONE; k=it.next()) {
            if (n == a.length) a=Arrays.copyOf(a, n*2);
            a[n++]=k;
        }
        return Arrays.copyOf(a,n);
    }
    private static <P> int spanAt(List<Span<P>> spans,int pos) {
        int lo=0,hi=spans.size();
        while(lo<hi){int mid=(lo+hi)>>>1;if(spans.get(mid).end<=pos)lo=mid+1;else hi=mid;}
        return lo;
    }
    private static <P> int width(List<Span<P>> spans,String s,int a,int b,ToIntBiFunction<P,String> f) {
        int total=0;
        for(int k=spanAt(spans,a);k<spans.size();k++){
            var v=spans.get(k); if(v.start>=b)break;
            total+=f.applyAsInt(v.part,s.substring(Math.max(a,v.start),Math.min(b,v.end)));
        }
        return total;
    }
    private static <P> List<Piece<P>> pieces(List<Span<P>> spans,String s,int a,int b) {
        var result=new ArrayList<Piece<P>>();
        for(int k=spanAt(spans,a);k<spans.size();k++){
            var v=spans.get(k); if(v.start>=b)break;
            result.add(new Piece<>(v.part,s.substring(Math.max(a,v.start),Math.min(b,v.end))));
        }
        return result;
    }

    // Both paint and admission use the same metrics. Shadow/underline needs a real pixel too.
    static int inkHeight(int lineHeight,float scale,boolean decoration) {
        return Math.max(1,(int)Math.ceil((lineHeight + (decoration ? 1 : 0))*scale));
    }
    static int gap(int clientMinimum,int authored,float scale) {
        return Math.max(authored,(int)Math.ceil(clientMinimum*scale));
    }
}
