package com.bubbleanyway.client;

import com.bubbleanyway.config.BubbleClientConfig;
import com.bubbleanyway.data.BubbleSpec;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.ModList;

/** A client-only, optional public-ABI adapter. No Sightplane classes are loaded on servers or
 * standalone clients. All handles are resolved together before this skin can own a bubble. */
final class SightplaneSkin {
    private static final String PKG = "dev.sightplane.ui.";
    private static Adapter adapter;
    private static boolean attempted;
    static Adapter current() {
        if (!BubbleAppearance.enabled()) return null;
        if (!attempted) {
            attempted = true;
            if (ModList.get().isLoaded("sightplane_ui")) {
                try { adapter = new Adapter(); }
                catch (ReflectiveOperationException | LinkageError ex) {
                    LogUtils.getLogger().warn("Sightplane UI notification API unavailable; using original bubbles", ex);
                }
            }
        }
        return adapter;
    }

    static boolean standardSurface(BubbleSpec spec) {
        String tex = spec.backgroundTexture();
        return tex.isBlank() ? spec.backgroundColor() == BubbleSpec.DEFAULT_BACKGROUND_COLOR
                : tex.equals("bubble_anyway:textures/gui/background.png")
                || tex.equals("bubble_anyway:textures/gui/background_modern.png");
    }

    static void clearLabels() {
        if (adapter != null) adapter.clearLabels();
    }
    static final class Adapter {
        private final MethodHandle measureLabel, paintLabel, closeLabels;
        private boolean labelApiActive = true;
        final MethodHandle rect, edge, button, face, scale, generation, density, inset, gap;
        final int neutral, border, text;
        final BubbleGlass glass;
        private Adapter() throws ReflectiveOperationException {
            Class<?> r = Class.forName(PKG+"UiGeometry$Rect"), t = Class.forName(PKG+"HoloTheme");
            Class<?> ui = Class.forName(PKG+"HoloUi"), btn = Class.forName(PKG+"UiButton");
            Class<?> fonts = Class.forName(PKG+"UiFonts"), fs = Class.forName(PKG+"UiFontScale");
            Class<?> tokens = Class.forName(PKG+"UiTokens");
            Class<?> d=Class.forName(PKG+"UiDensity"), sp=Class.forName(PKG+"UiSpacing");
            var l = MethodHandles.publicLookup();
            // Same public typography API used by UiButton itself. Labels are painted once,
            // without inheriting a vanilla or authored drop-shadow in the styled surface.
            Class<?> type=Class.forName(PKG+"UiTypography");
            Object typography=type.getConstructor().newInstance();
            measureLabel=l.unreflect(type.getMethod("measure",Component.class,int.class,int.class)).bindTo(typography);
            paintLabel=l.unreflect(type.getMethod("draw",GuiGraphics.class,Component.class,int.class,int.class,
                    int.class,int.class,int.class)).bindTo(typography);
            closeLabels=l.unreflect(type.getMethod("close")).bindTo(typography);
            density=l.unreflect(d.getMethod("requested")).asType(MethodType.methodType(Object.class));
            inset=l.unreflect(d.getMethod("insetPx")).asType(MethodType.methodType(int.class,Object.class));
            gap=MethodHandles.filterReturnValue(l.unreflect(d.getMethod("spacing")),l.unreflect(sp.getMethod("controlRowGapPx")))
                    .asType(MethodType.methodType(int.class,Object.class));
            Object theme = t.getMethod("defaults").invoke(null);
            rect = l.findConstructor(r, MethodType.methodType(void.class,int.class,int.class,int.class,int.class))
                    .asType(MethodType.methodType(Object.class,int.class,int.class,int.class,int.class));
            edge = l.unreflect(ui.getMethod("hairlineFrame",GuiGraphics.class,r,int.class))
                    .asType(MethodType.methodType(void.class,GuiGraphics.class,Object.class,int.class));
            button = MethodHandles.insertArguments(l.unreflect(btn.getMethod("buttonFace",GuiGraphics.class,r,t,
                    boolean.class,boolean.class,boolean.class,boolean.class)),2,theme)
                    .asType(MethodType.methodType(void.class,GuiGraphics.class,Object.class,
                            boolean.class,boolean.class,boolean.class,boolean.class));
            face = l.unreflect(fonts.getMethod("nativeFont",Font.class));
            scale = MethodHandles.filterReturnValue(l.unreflect(fs.getMethod("requested")),l.unreflect(fs.getMethod("value")));
            generation = l.unreflect(fonts.getMethod("fontGeneration"));
            neutral = tokens.getField("NEUTRAL").getInt(null);
            border = tokens.getField("PANEL_BORDER").getInt(null);
            text = tokens.getField("TEXT").getInt(null);
            BubbleGlass surface=null;
            try{surface=new BubbleGlass();}
            catch(ReflectiveOperationException|LinkageError unavailable){
                LogUtils.getLogger().warn("Shared notification Gaussian unavailable; keeping tint",unavailable);
            }
            glass=surface;

        }
        int labelWidth(Component text,int cap,int limit) {
            if (!labelApiActive) return -1;
            try { return (int)measureLabel.invokeExact(text,cap,limit); }
            catch (Throwable ex) { labelFailure(ex); return -1; }
        }
        boolean label(GuiGraphics g,Component text,int x,int y,int cap,int limit,int color) {
            if (!labelApiActive) return false;
            try { int ignored = (int)paintLabel.invokeExact(g,text,x,y,cap,limit,color); }
            catch (Throwable ex) { labelFailure(ex); }
            // A failure may happen after drawing: don't issue a second text pass in this frame.
            return true;
        }
        void clearLabels() {
            try { closeLabels.invokeExact(); }
            catch (Throwable ex) { labelFailure(ex); }
        }
        private void labelFailure(Throwable ex) {
            BubbleAppearance.checkFatal(ex);
            if (labelApiActive) LogUtils.getLogger().warn("Shared button label unavailable; using native text without shadow",ex);
            labelApiActive=false;
        }
        Object density() {try{return (Object)density.invokeExact();}catch(Throwable ex){disable(ex);return null;}}
        int metric(Object d,boolean panel) {
            try {return panel?(int)inset.invokeExact(d):(int)gap.invokeExact(d);}
            catch(Throwable ex){disable(ex);return panel?24:6;}
        }
        Font font(Font f) { try {return (Font)face.invokeExact(f);} catch(Throwable ex){disable(ex);return f;} }
        float textScale() {try{return (float)(double)scale.invokeExact();}catch(Throwable ex){disable(ex);return 1f;}}
        long revision() {try{return (long)generation.invokeExact();}catch(Throwable ex){disable(ex);return 0;}}
        Object bounds(int x,int y,int w,int h) {
            try{return (Object)rect.invokeExact(x,y,w,h);}catch(Throwable ex){disable(ex);return null;}
        }
        int ink(int source) {
            int rgb = source & 0xffffff;
            return rgb == 0x555555 || rgb == 0xffffff ? source & 0xff000000 | text & 0xffffff : source;
        }
        boolean panel(GuiGraphics g,Object bounds,int w,int h,float fade) {
            if (bounds==null) return false;
            try {
                var settings=BubbleAppearance.settings();
                g.fill(0,0,w,h,alpha(settings.rgb()|(int)Math.round(255*settings.opacity())<<24,fade));
                edge.invokeExact(g,bounds,alpha(border,fade));
                return true;
            } catch(Throwable ex){disable(ex);return false;}
        }
        boolean control(GuiGraphics g,Object bounds,boolean enabled,boolean hot,boolean down,float fade) {
            if(bounds==null)return false;
            boolean tinted=fade<.999f;
            float cr=1,cg=1,cb=1,ca=1;
            if(tinted){
                float[] prev=RenderSystem.getShaderColor();cr=prev[0];cg=prev[1];cb=prev[2];ca=prev[3];
                g.flush();RenderSystem.disableDepthTest();RenderSystem.setShaderColor(cr,cg,cb,ca*fade);
            }
            try{button.invokeExact(g,bounds,enabled,hot,down,false);return true;}
            catch(Throwable ex){disable(ex);return false;}
            finally {if(tinted){g.flush();RenderSystem.setShaderColor(cr,cg,cb,ca);RenderSystem.disableDepthTest();}}
        }
    }
    private static int alpha(int argb,float f){return (argb&0xffffff) | Math.round((argb>>>24)*f)<<24;}
    private static void disable(Throwable ex) {
        if(ex instanceof VirtualMachineError fatal)throw fatal;
        if(ex instanceof ThreadDeath fatal)throw fatal;
        if(adapter!=null)LogUtils.getLogger().warn("Sightplane UI skin became unavailable; restoring original bubbles",ex);
        adapter=null;
    }
    private SightplaneSkin() {}
}