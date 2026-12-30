package com.bubbleanyway.client;

/** Bubble-local equal peer packing. All dimensions are in the same logical
 * coordinates as rendering and hit testing. The remainder is distributed
 * exactly once, leaving at most one logical unit difference between peers. */
final class BubbleControlRows {
    static final int MIN_PEER_WIDTH=40;
    static int inset(int width,int requested){return Math.max(0,Math.min(requested,(Math.max(1,width)-1)/2));}
    static int capacity(int available,int gap,boolean vertical){
        if(vertical)return 1;
        return Math.max(1,(available+gap)/(MIN_PEER_WIDTH+gap));
    }
    static int width(int available,int gap,int count,int index){
        int room=available-(count-1)*gap;
        return room/count+(index<room%count?1:0);
    }
    private BubbleControlRows(){}
}
