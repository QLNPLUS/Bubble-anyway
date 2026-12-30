package com.bubbleanyway.client;

import com.bubbleanyway.BubbleAnyway;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.event.ToastAddEvent;
import org.lwjgl.glfw.GLFW;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = BubbleAnyway.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class BubbleAnywayClient {
    @net.minecraftforge.eventbus.api.SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void gameplayNotice(net.minecraftforge.client.event.ClientChatReceivedEvent.System event) {
        if (com.bubbleanyway.api.client.BusinessNotices.tryAcceptSystem(event.getMessage(), event.isOverlay())) event.setCanceled(true);
    }

    private BubbleAnywayClient() {
    }

    @SubscribeEvent
    public static void registerCommands(net.minecraftforge.client.event.RegisterClientCommandsEvent event) {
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

    @SubscribeEvent
    public static void renderHud(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen != null) {
            return;
        }

        BubbleOverlay.renderTop(
                event.getGuiGraphics(),
                event.getPartialTick(),
                minecraft.getWindow().getGuiScaledWidth(),
                minecraft.getWindow().getGuiScaledHeight());
    }

    @SubscribeEvent
    public static void renderScreenPre(ScreenEvent.Render.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !(event.getScreen() instanceof PauseScreen)) {
            return;
        }

        // Draw ordinary bubbles before PauseScreen.render() starts. The pause screen then
        // covers the complete bubble unit, including its icon and text.
        BubbleOverlay.renderTop(
                event.getGuiGraphics(),
                event.getPartialTick(),
                event.getScreen().width,
                event.getScreen().height,
                com.bubbleanyway.data.BubbleSpec.RenderLayer.BELOW_PAUSE);
    }

    @SubscribeEvent
    public static void renderScreen(ScreenEvent.Render.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }

        if (event.getScreen() instanceof PauseScreen) {
            BubbleOverlay.renderTop(
                    event.getGuiGraphics(),
                    event.getPartialTick(),
                    event.getScreen().width,
                    event.getScreen().height,
                    com.bubbleanyway.data.BubbleSpec.RenderLayer.ABOVE_PAUSE);
            return;
        }

        BubbleOverlay.renderTop(
                event.getGuiGraphics(),
                event.getPartialTick(),
                event.getScreen().width,
                event.getScreen().height);
    }

    @SubscribeEvent
    public static void replaceToast(ToastAddEvent event) {
        BubbleToastIntegration.handle(event);
    }

    @SubscribeEvent
    public static void screenMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return;
        }

        com.bubbleanyway.data.BubbleSpec.RenderLayer layer = event.getScreen() instanceof PauseScreen
                ? com.bubbleanyway.data.BubbleSpec.RenderLayer.ABOVE_PAUSE
                : null;
        if (BubbleOverlay.handleMouseClick(event.getMouseX(), event.getMouseY(), event.getButton(),
                event.getScreen().width, event.getScreen().height, layer)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            Minecraft minecraft = Minecraft.getInstance();
            BubbleAppearance.tick();
            BubbleOverlay.clientTick(minecraft);
            BubbleDiagnostics.clientTick(minecraft);
        }
    }
}
