package com.bubbleanyway.client;

import com.bubbleanyway.BubbleAnyway;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ToastAddEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

@Mod(value = BubbleAnyway.MOD_ID, dist = Dist.CLIENT)
public final class BubbleAnywayClient {
    public static void gameplayNotice(net.neoforged.neoforge.client.event.ClientChatReceivedEvent.System event) {
        if (com.bubbleanyway.api.client.BusinessNotices.tryAcceptSystem(event.getMessage(), event.isOverlay())) event.setCanceled(true);
    }

    public BubbleAnywayClient(IEventBus modEventBus) {
        modEventBus.addListener((net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent event) ->
            event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager -> BubbleOverlay.invalidateResources()));
        modEventBus.addListener((net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) -> event.enqueueWork(BubbleAppearance::init));
        NeoForge.EVENT_BUS.addListener(BubbleAnywayClient::registerCommands);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, BubbleAnywayClient::gameplayNotice);
        NeoForge.EVENT_BUS.addListener(BubbleAnywayClient::replaceToast);
        NeoForge.EVENT_BUS.addListener(BubbleAnywayClient::renderHudLayerPost);
        NeoForge.EVENT_BUS.addListener(BubbleAnywayClient::renderScreenPre);
        NeoForge.EVENT_BUS.addListener(BubbleAnywayClient::renderScreenPost);
        NeoForge.EVENT_BUS.addListener(BubbleAnywayClient::screenMousePressed);
        NeoForge.EVENT_BUS.addListener(BubbleAnywayClient::clientTick);
    }

    public static void registerCommands(net.neoforged.neoforge.client.event.RegisterClientCommandsEvent event) {
        var useSkin = net.minecraft.commands.Commands.literal("sightplane")
                .then(net.minecraft.commands.Commands.argument("enabled", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                        .executes(ctx -> {
                            boolean on=com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx,"enabled");
                            if(!BubbleAppearance.setEnabled(on)){
                                ctx.getSource().sendFailure(net.minecraft.network.chat.Component.translatable("bubble_anyway.skin.save_failed"));
                                return 0;
                            }
                            ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.translatable(
                                    on ? "bubble_anyway.skin.auto" : "bubble_anyway.skin.original"),false);
                            return 1;
                        }));
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("bubbleui").then(useSkin));
    }

    public static void renderScreenPre(ScreenEvent.Render.Pre event) {
        if (Minecraft.getInstance().level != null
                && event.getScreen() instanceof net.minecraft.client.gui.screens.PauseScreen) {
            BubbleOverlay.render(event.getGuiGraphics(), event.getPartialTick(),
                    com.bubbleanyway.data.BubbleSpec.RenderLayer.BELOW_PAUSE);
        }
    }

    /** Render after vanilla's last HUD layer, including chat and the hotbar. */
    public static void renderHudLayerPost(RenderGuiLayerEvent.Post event) {
        if (Minecraft.getInstance().screen == null
                && VanillaGuiLayers.SAVING_INDICATOR.equals(event.getName())) {
            BubbleOverlay.render(event.getGuiGraphics(), event.getPartialTick());
        }
    }

    public static void replaceToast(ToastAddEvent event) {
        BubbleToastIntegration.handle(event);
    }

    /** Render after the current screen so bubbles stay visible over mod GUIs. */
    public static void renderScreenPost(ScreenEvent.Render.Post event) {
        if (Minecraft.getInstance().screen != null) {
            if (event.getScreen() instanceof net.minecraft.client.gui.screens.PauseScreen) {
                BubbleOverlay.render(event.getGuiGraphics(), event.getPartialTick(),
                        com.bubbleanyway.data.BubbleSpec.RenderLayer.ABOVE_PAUSE);
            } else {
                BubbleOverlay.render(event.getGuiGraphics(), event.getPartialTick());
            }
        }
    }

    public static void screenMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return;
        }
        com.bubbleanyway.data.BubbleSpec.RenderLayer layer =
                event.getScreen() instanceof net.minecraft.client.gui.screens.PauseScreen
                        ? com.bubbleanyway.data.BubbleSpec.RenderLayer.ABOVE_PAUSE : null;
        if (BubbleOverlay.handleMouseClick(event.getMouseX(), event.getMouseY(), event.getButton(),
                event.getScreen().width, event.getScreen().height, layer)) {
            event.setCanceled(true);
        }
    }

    public static void clientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        BubbleAppearance.tick();
        BubbleOverlay.clientTick(minecraft);
        BubbleDiagnostics.clientTick(minecraft);
    }
}
