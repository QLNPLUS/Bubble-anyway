package com.bubbleanyway.client;

import com.bubbleanyway.network.BubbleNetwork;
import com.bubbleanyway.network.BubblePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.render.RenderTickCounter;

public final class BubbleAnywayClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) ->
                !com.bubbleanyway.api.client.BusinessNotices.tryAcceptSystem(message, overlay));
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client,screen,width,height)->{
            net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents.allowMouseClick(screen).register((view,x,y,button)->
                    client.world==null||!BubbleOverlay.handleMouseClick(x,y,button,view.width,view.height,
                        view instanceof net.minecraft.client.gui.screen.GameMenuScreen
                            ? com.bubbleanyway.data.BubbleSpec.RenderLayer.ABOVE_PAUSE : null));
            net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.beforeRender(screen).register((view,g,x,y,delta)->{
                if(client.world!=null && view instanceof net.minecraft.client.gui.screen.GameMenuScreen)
                    BubbleOverlay.render(g,delta,com.bubbleanyway.data.BubbleSpec.RenderLayer.BELOW_PAUSE);
            });
            net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.afterRender(screen).register((view,g,x,y,delta)->{
                if(client.world!=null) BubbleOverlay.render(g,delta,
                        view instanceof net.minecraft.client.gui.screen.GameMenuScreen
                            ? com.bubbleanyway.data.BubbleSpec.RenderLayer.ABOVE_PAUSE : null);
            });
        });
        net.fabricmc.fabric.api.resource.ResourceManagerHelper.get(net.minecraft.resource.ResourceType.CLIENT_RESOURCES)
                .registerReloadListener(new net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener(){
                    public net.minecraft.util.Identifier getFabricId(){return net.minecraft.util.Identifier.of("bubble_anyway","layout_cache");}
                    public void reload(net.minecraft.resource.ResourceManager manager){BubbleOverlay.invalidateResources();}
                });
        BubbleThemeClientCache.setThemeRequester(themeId ->
                ClientPlayNetworking.send(com.bubbleanyway.network.BubbleThemeRequestPayload.request(themeId)));
        HudRenderCallback.EVENT.register((drawContext, tickCounter) -> {
            if (net.minecraft.client.MinecraftClient.getInstance().currentScreen == null) {
                BubbleOverlay.render(drawContext, tickCounter.getTickDelta(false));
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            com.bubbleanyway.config.BubbleClientConfig.tick();
            BubbleOverlay.clientTick(client);
            BubbleDiagnostics.clientTick(client);
        });
        ClientPlayNetworking.registerGlobalReceiver(BubblePayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                if (payload.clear()) {
                    BubbleOverlay.clear();
                } else {
                    BubbleOverlay.enqueue(payload.spec(), true);
                }
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(com.bubbleanyway.network.BubbleThemePayload.ID, (payload, context) ->
                context.client().execute(payload::handleClient));
        ClientPlayNetworking.registerGlobalReceiver(com.bubbleanyway.network.BubbleThemeSyncPayload.ID, (payload, context) ->
                context.client().execute(() -> {
                    if (payload.replace()) {
                        BubbleThemeClientCache.replaceServerThemes(payload.themes());
                    } else {
                        BubbleThemeClientCache.mergeServerThemes(payload.themes());
                    }
                }));
    }
}
