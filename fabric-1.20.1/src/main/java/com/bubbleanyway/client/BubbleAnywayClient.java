package com.bubbleanyway.client;

import com.bubbleanyway.network.BubbleNetwork;
import com.bubbleanyway.network.BubblePayload;
import com.bubbleanyway.network.BubbleThemePayload;
import com.bubbleanyway.network.BubbleThemeSyncPayload;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;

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
                    public net.minecraft.util.Identifier getFabricId(){return new net.minecraft.util.Identifier("bubble_anyway","layout_cache");}
                    public void reload(net.minecraft.resource.ResourceManager manager){BubbleOverlay.invalidateResources();}
                });
        BubbleThemeClientCache.setThemeRequester(themeId -> {
            var buffer = net.fabricmc.fabric.api.networking.v1.PacketByteBufs.create();
            com.bubbleanyway.network.BubbleThemeRequestPayload.encode(
                    buffer, com.bubbleanyway.network.BubbleThemeRequestPayload.request(themeId));
            ClientPlayNetworking.send(BubbleNetwork.THEME_REQUEST_CHANNEL, buffer);
        });
        HudRenderCallback.EVENT.register((drawContext, tickDelta) -> {
            if (net.minecraft.client.MinecraftClient.getInstance().currentScreen == null) {
                BubbleOverlay.render(drawContext, tickDelta);
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            com.bubbleanyway.config.BubbleClientConfig.tick();
            BubbleOverlay.clientTick(client);
            BubbleDiagnostics.clientTick(client);
        });
        ClientPlayNetworking.registerGlobalReceiver(BubbleNetwork.CHANNEL, (client, handler, buffer, responseSender) -> {
            BubblePayload payload = BubblePayload.decode(buffer);
            client.execute(() -> {
                if (payload.clear()) {
                    BubbleOverlay.clear();
                } else {
                    BubbleOverlay.enqueue(payload.spec(), true);
                }
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(BubbleNetwork.THEME_CHANNEL, (client, handler, buffer, responseSender) -> {
            BubbleThemePayload payload = BubbleThemePayload.decode(buffer);
            client.execute(payload::handleClient);
        });
        ClientPlayNetworking.registerGlobalReceiver(BubbleNetwork.THEME_SYNC_CHANNEL, (client, handler, buffer, responseSender) -> {
            BubbleThemeSyncPayload payload = BubbleThemeSyncPayload.decode(buffer);
            client.execute(() -> {
                if (payload.replace()) {
                    com.bubbleanyway.client.BubbleThemeClientCache.replaceServerThemes(payload.themes());
                } else {
                    com.bubbleanyway.client.BubbleThemeClientCache.mergeServerThemes(payload.themes());
                }
            });
        });
    }
}
