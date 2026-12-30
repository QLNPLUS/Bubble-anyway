package com.bubbleanyway.client;
final class RowsCheck {
 public static void main(String[] args){
  int n=0;
  for(int w=1;w<=512;w++)for(int requested:new int[]{0,6,10,16,64,128})
   for(int gap:new int[]{0,1,2,6,12,64})for(int count=1;count<=12;count++)for(boolean vertical:new boolean[]{true,false}){
    int inset=BubbleControlRows.inset(w,requested),available=w-2*inset;
    int capacity=BubbleControlRows.capacity(available,gap,vertical);
    for(int start=0;start<count;start+=capacity){
     int peers=Math.min(capacity,count-start),x=inset,min=Integer.MAX_VALUE,max=0;
     for(int i=0;i<peers;i++){
      int size=BubbleControlRows.width(available,gap,peers,i);
      if(size<1||x<inset||x+size>w-inset)throw new AssertionError();
      min=Math.min(min,size);max=Math.max(max,size);x+=size+gap;
     }
     if(x-gap!=w-inset||max-min>1)throw new AssertionError();
     n++;
    }
   }
  System.out.println("ROW_CASES_OK "+n);
 }
}
