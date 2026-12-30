package com.bubbleanyway.client;

import com.bubbleanyway.config.BubbleClientConfig;
import com.bubbleanyway.config.NativeBubbleConfigEditor;
import com.electronwill.nightconfig.toml.TomlParser;
import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;

import java.lang.invoke.*;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/** One owner for the optional notification surface. The ordinary Forge file is
 * left to Forge; the separate appearance store uses the UI Library's validated,
 * byte-preserving optimistic transactions. Legacy appearance is inherited once. */
final class BubbleAppearance {
    static final String PREFIX="dev.sightplane.ui.config.";
    record Settings(boolean enabled, boolean blurEnabled, double blurStrength,
                    double opacity, String tintColor, boolean businessNotices) {
        Settings {
            if (!Double.isFinite(blurStrength) || blurStrength<0 || blurStrength>3
                    || !Double.isFinite(opacity) || opacity<0 || opacity>1
                    || !tintColor.matches("#[0-9a-fA-F]{6}"))
                throw new IllegalArgumentException("Invalid notification surface");
        }
        int rgb(){return Integer.parseInt(tintColor.substring(1),16);}
    }
    static final Settings DEFAULT=new Settings(true,true,2.0,.35,"#303030",true);
    private static Object store;
    private static MethodHandle poll,snapshot,set,accepted;
    private static Settings current=DEFAULT;

    static void init() {
        if (store!=null || !ModList.get().isLoaded("sightplane_ui")) return;
        try {
            var schemaClass=Class.forName(PREFIX+"UiConfigSchema");
            var valueClass=Class.forName(PREFIX+"UiConfigSchema$Value");
            var storeClass=Class.forName(PREFIX+"UiConfig");
            var entryClass=Class.forName(PREFIX+"UiConfigRegistry$Entry");
            var registryClass=Class.forName(PREFIX+"UiConfigRegistry");
            var l=MethodHandles.publicLookup();
            var key=schemaClass.getMethod("key",String.class,valueClass,Function.class,Object.class);
            Object bool=schemaClass.getMethod("bool").invoke(null),
                   strength=schemaClass.getMethod("number",double.class,double.class).invoke(null,0d,3d),
                   opacity=schemaClass.getMethod("number",double.class,double.class).invoke(null,0d,1d),
                   rgb=schemaClass.getMethod("rgb").invoke(null);
            var fields=List.of(key.invoke(null,"enabled",bool,(Function<Settings,Boolean>)Settings::enabled,true),
                    key.invoke(null,"blurEnabled",bool,(Function<Settings,Boolean>)Settings::blurEnabled,true),
                    key.invoke(null,"blurStrength",strength,(Function<Settings,Double>)Settings::blurStrength,2d),
                    key.invoke(null,"opacity",opacity,(Function<Settings,Double>)Settings::opacity,.35d),
                    key.invoke(null,"tintColor",rgb,(Function<Settings,String>)Settings::tintColor,"#303030"),
                    key.invoke(null,"businessNotices",bool,(Function<Settings,Boolean>)Settings::businessNotices,true));
            Object schema=schemaClass.getConstructor(java.util.Collection.class).newInstance(fields);
            // Never write over the old Forge-owned client.toml.
            String template="# Bubble Anyway notification appearance; font and density belong to Sightplane UI.\n"
                    +"enabled = "+BubbleClientConfig.sightplaneUi()+"\nblurEnabled = true\nblurStrength = 2.0\nopacity = 0.35\ntintColor = \"#303030\"\nbusinessNotices = "+BubbleClientConfig.businessNotices()+"\n";
            Path path=FMLPaths.CONFIGDIR.get().resolve("bubble_anyway/sightplane-appearance.toml");
            Object candidate=storeClass.getConstructor(Path.class,String.class,Function.class,schemaClass)
                    .newInstance(path,template,(Function<String,Settings>)BubbleAppearance::decode,schema);
            poll=l.unreflect(storeClass.getMethod("poll")).asType(MethodType.methodType(Object.class,Object.class));
            snapshot=l.unreflect(storeClass.getMethod("snapshot")).asType(MethodType.methodType(Object.class,Object.class));
            set=l.unreflect(storeClass.getMethod("set",String.class,String.class))
                    .asType(MethodType.methodType(Object.class,Object.class,String.class,String.class));
            Class<?> resultClass=Class.forName(PREFIX+"UiConfig$Result");
            accepted=l.unreflect(resultClass.getMethod("accepted")).asType(MethodType.methodType(boolean.class,Object.class));
            storeClass.getMethod("reload").invoke(candidate);
            Object entry=entryClass.getConstructor(String.class,String.class,Supplier.class)
                    .newInstance("bubble_anyway","configui.owner.bubble_anyway",(Supplier<Object>)()->candidate);
            registryClass.getMethod("register",entryClass).invoke(null,entry);
            store=candidate;
            if (ModList.get().isLoaded("sightplane_config_ui"))
                NativeBubbleConfigEditor.register();
            tick();
        }catch(ReflectiveOperationException|LinkageError|RuntimeException ex){
            LogUtils.getLogger().warn("Optional Sightplane appearance editor unavailable",ex);
        }
    }

    static void tick() {
        NativeBubbleConfigEditor.tick();
        if(store==null)return;
        try{Object ignored=(Object)poll.invokeExact(store);
            current=(Settings)(Object)snapshot.invokeExact(store);
        }catch(Throwable ex){checkFatal(ex);LogUtils.getLogger().warn("Keeping last accepted Bubble appearance",ex);}
    }
    static Settings settings(){return current;}
    static boolean businessNotices(){return store==null?BubbleClientConfig.businessNotices():current.businessNotices();}
    static boolean enabled(){return store==null?BubbleClientConfig.sightplaneUi():current.enabled();}
    static boolean setEnabled(boolean enabled){
        if(store==null){BubbleClientConfig.setSightplaneUi(enabled);return true;}
        try{
            Object result=(Object)set.invokeExact(store,"enabled",String.valueOf(enabled));
            current=(Settings)(Object)snapshot.invokeExact(store);
            return (boolean)accepted.invokeExact(result);
        }catch(Throwable ex){checkFatal(ex);LogUtils.getLogger().warn("Unable to save Bubble appearance",ex);return false;}
    }
    private static Settings decode(String input){
        var map=new TomlParser().parse(input.startsWith("\uFEFF")?input.substring(1):input);
        return new Settings(bool(map.get("enabled"),true),bool(map.get("blurEnabled"),true),
                number(map.get("blurStrength"),2.0),number(map.get("opacity"),.35),
                map.get("tintColor")==null?"#303030":map.get("tintColor").toString(), bool(map.get("businessNotices"),BubbleClientConfig.businessNotices()));
    }
    private static boolean bool(Object x, boolean fallback){
        if(x==null)return fallback;if(x instanceof Boolean b)return b;throw new IllegalArgumentException("Expected boolean");
    }
    private static double number(Object x,double fallback) {
        if(x==null)return fallback;if(x instanceof Number n)return n.doubleValue();throw new IllegalArgumentException("Expected number");
    }
    static void checkFatal(Throwable ex){
        if(ex instanceof VirtualMachineError vm)throw vm;
        if(ex instanceof ThreadDeath td)throw td;
    }
    private BubbleAppearance(){}
}
