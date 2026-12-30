package com.bubbleanyway.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.gui.GuiGraphics;
import java.lang.invoke.*;
import java.util.*;

/** Optional shared Gaussian surfaces. Stationary panels share ONE cropped blur.
 * If movement, alpha, or overlap requires ordered composition, capture a scene
 * once using the library's continuous frost pass and blend each plate in order.
 * This does not duplicate shaders or filter work per notification. */
final class BubbleGlass {
    private static final String PKG="dev.sightplane.ui.";
    record Plate(float x,float y,float w,float h,float alpha) {
        int left(){return (int)Math.ceil(x);} int top(){return (int)Math.ceil(y);}
        int width(){return (int)Math.floor(x+w)-left();} int height(){return (int)Math.floor(y+h)-top();}
        boolean intersects(Plate p){return x<p.x+p.w && p.x<x+w && y<p.y+p.h && p.y<y+h;}
        boolean aligned(){return alpha>=.999f && left()==x && top()==y && width()==w && height()==h;}
    }
    final Object backdrop,frost;
    final MethodHandle styleCtor,draw,blurred,filterPasses,filterPixels,capture,paint,closeBackdrop,closeFrost;
    boolean dynamicCaptured;
    int passes; long filterPixelEstimate; String mode="off";
    private boolean needsRelease;
    private Object style; private float styleStrength=-1;
    BubbleGlass() throws ReflectiveOperationException {
        var surface=Class.forName(PKG+"UiPanelBackdrop");
        var styleClass=Class.forName(PKG+"UiPanelBackdrop$Style");
        var receiptClass=Class.forName(PKG+"UiPanelBackdrop$Receipt");
        var slot=Class.forName(PKG+"SlotFrost");
        var l=MethodHandles.publicLookup();
        backdrop=surface.getConstructor().newInstance();
        frost=slot.getMethod("continuousTooltip").invoke(null);
        styleCtor=l.findConstructor(styleClass,MethodType.methodType(void.class,int.class,float.class,float.class,int.class))
                .asType(MethodType.methodType(Object.class,int.class,float.class,float.class,int.class));
        draw=l.unreflect(surface.getMethod("draw",GuiGraphics.class,Collection.class,int.class,int.class,styleClass))
                .asType(MethodType.methodType(Object.class,Object.class,GuiGraphics.class,Collection.class,int.class,int.class,Object.class));
        blurred=l.unreflect(receiptClass.getMethod("blurred")).asType(MethodType.methodType(boolean.class,Object.class));
        filterPasses=l.unreflect(receiptClass.getMethod("filterPasses")).asType(MethodType.methodType(int.class,Object.class));
        filterPixels=l.unreflect(receiptClass.getMethod("filterPixels")).asType(MethodType.methodType(long.class,Object.class));
        capture=l.unreflect(slot.getMethod("capture",GuiGraphics.class,float.class))
                .asType(MethodType.methodType(boolean.class,Object.class,GuiGraphics.class,float.class));
        paint=l.unreflect(slot.getMethod("paint",GuiGraphics.class,List.class,int.class,int.class,int.class))
                .asType(MethodType.methodType(boolean.class,Object.class,GuiGraphics.class,List.class,int.class,int.class,int.class));
        closeBackdrop=l.unreflect(surface.getMethod("close")).asType(MethodType.methodType(void.class,Object.class));
        closeFrost=l.unreflect(slot.getMethod("close")).asType(MethodType.methodType(void.class,Object.class));
    }
    void begin(GuiGraphics gui,SightplaneSkin.Adapter skin,List<Plate> plates,int screenW,int screenH,boolean forceOrdered) {
        passes=0; filterPixelEstimate=0; dynamicCaptured=false; mode="off";
        var settings=BubbleAppearance.settings();
        if(plates.isEmpty() || !settings.blurEnabled() || settings.blurStrength()==0 || settings.opacity()>=1) {
            release();return;
        }
        float strength=(float)settings.blurStrength();
        boolean dynamic=forceOrdered;
        for(int i=0;i<plates.size();i++){
            if(!plates.get(i).aligned()) {dynamic=true;break;}
            for(int j=0;j<i;j++)if(plates.get(i).intersects(plates.get(j))) {dynamic=true;break;}
            if(dynamic)break;
        }
        try{
            needsRelease=true;
            if(dynamic){
                // Capture before any foreground. Each animation's scene-alpha
                // is applied with its own fade when that bubble is painted.
                dynamicCaptured=(boolean)capture.invokeExact(frost,gui,strength);
                if(dynamicCaptured){passes=3;mode="continuous";}
                return;
            }
            if(style==null||styleStrength!=strength){
                style=(Object)styleCtor.invokeExact(0,0f,strength,0);
                styleStrength=strength;
            }
            var rects=new ArrayList<Object>(plates.size());
            for(Plate p:plates){
                var r=skin.bounds(p.left(),p.top(),p.width(),p.height());
                if(r!=null)rects.add(r);
            }
            Object receipt=(Object)draw.invokeExact(backdrop,gui,(Collection<?>)rects,screenW,screenH,style);
            if((boolean)blurred.invokeExact(receipt)){
                passes=(int)filterPasses.invokeExact(receipt);filterPixelEstimate=(long)filterPixels.invokeExact(receipt);
                mode="cropped";
            }
        }catch(Throwable ex){fail(ex);}
    }
    void paint(GuiGraphics gui,SightplaneSkin.Adapter skin,Plate plate){
        if(!dynamicCaptured)return;
        Object bounds=skin.bounds(plate.left(),plate.top(),plate.width(),plate.height());
        if(bounds==null || plate.width()<=0 || plate.height()<=0)return;
        try{boolean ignored=(boolean)paint.invokeExact(frost,gui,(List<?>)List.of(bounds),0,0,Math.round(plate.alpha()*255));}
        catch(Throwable ex){fail(ex);}
    }
    void release() {
        if(!needsRelease)return;
        needsRelease=false;dynamicCaptured=false;passes=0;filterPixelEstimate=0;
        try{closeBackdrop.invokeExact(backdrop);closeFrost.invokeExact(frost);}
        catch(Throwable ex){BubbleAppearance.checkFatal(ex);LogUtils.getLogger().warn("Bubble Gaussian cleanup failed",ex);}
    }
    private boolean logged=false;
    private void fail(Throwable ex){
        BubbleAppearance.checkFatal(ex); dynamicCaptured=false; passes=0; mode="fallback";
        if(!logged){logged=true;LogUtils.getLogger().warn("Bubble glass unavailable; using translucent tint",ex);}
    }
}
