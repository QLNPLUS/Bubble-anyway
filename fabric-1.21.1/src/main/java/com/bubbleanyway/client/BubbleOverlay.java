package com.bubbleanyway.client;

import com.bubbleanyway.data.BubbleSpec;
import com.bubbleanyway.data.BubbleControl;
import com.bubbleanyway.data.BubbleControls;
import com.bubbleanyway.data.BubbleControlStyle;
import com.bubbleanyway.network.BubbleNetwork;
import com.bubbleanyway.kubejs.BubbleKubeJSBindings;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.registry.Registries;
import net.minecraft.resource.Resource;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;
import net.minecraft.util.Identifier;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.TextColor;
import net.minecraft.client.gui.screen.GameMenuScreen;

public final class BubbleOverlay {
    private static final int SCREEN_MARGIN = 6;
    private static final float MIN_RENDER_ALPHA = 0.02F;
    private static final float BELOW_PAUSE_Z = -1000.0F;
    private static final float ABOVE_PAUSE_Z = 1000.0F;
    private static final long NOT_CLOSING = Long.MIN_VALUE;
    private static final List<ActiveBubble> ACTIVE = new ArrayList<>();
    private static final List<QueuedBubble> PENDING = new ArrayList<>();
    private static final Map<Identifier, TextureSize> TEXTURE_SIZES = new HashMap<>();
    private static final Map<String, ItemStack> ICON_STACKS = new HashMap<>();
    private static long sequence;
    private static long logicalNow;
    private static long wallClockNow;
    private static boolean clockInitialized;
    private static boolean renderCallbackSeen;
    private static String pressedBubbleId = "";
    private static String pressedControlId = "";
    private static long pressedUntil;

    private BubbleOverlay() {
    }

    public static synchronized boolean enqueue(BubbleSpec spec) {
        return enqueue(spec, false);
    }

    public static synchronized boolean enqueue(BubbleSpec spec, boolean serverSourced) {
        if (MinecraftClient.getInstance().world == null) {
            return false;
        }
        if (spec.remove()) {
            return requestRemoval(spec.id(), animationNow(MinecraftClient.getInstance().isPaused()));
        }
        if (spec.replace()) {
            ACTIVE.removeIf(active -> active.spec().id().equals(spec.id()));
            PENDING.removeIf(queued -> queued.spec().id().equals(spec.id()));
        }
        PENDING.add(new QueuedBubble(spec, sequence++, serverSourced));
        PENDING.sort(Comparator.comparingInt((QueuedBubble queued) -> queued.spec().priority()).reversed()
                .thenComparingLong(QueuedBubble::sequence));
        return true;
    }

    public static synchronized boolean handleMouseClick(
            double mouseX, double mouseY, int button, int screenWidth, int screenHeight,
            BubbleSpec.RenderLayer layer) {
        if (button != 0 || MinecraftClient.getInstance().world == null
                || MinecraftClient.getInstance().currentScreen == null) {
            return false;
        }

        MinecraftClient minecraft = MinecraftClient.getInstance();
        long now = animationNow(minecraft.isPaused());
        List<ActiveBubble> visible = snapshot(now, minecraft.textRenderer, screenWidth, screenHeight);
        if (layer != null) {
            visible = visible.stream().filter(active -> active.spec().renderLayer() == layer).toList();
        }
        List<RenderBubble> placements = buildPlacements(visible, minecraft.textRenderer, screenWidth, screenHeight);
        placements.sort(Comparator.comparingInt((RenderBubble bubble) -> bubble.active().spec().priority())
                .thenComparingLong(bubble -> bubble.active().sequence()));
        for (int index = placements.size() - 1; index >= 0; index--) {
            RenderBubble placement = placements.get(index);
            double localX = (mouseX - placement.targetX()) / placement.active().spec().scale();
            double localY = (mouseY - placement.targetY()) / placement.active().spec().scale();
            for (ControlPlacement control : placement.layout().controls()) {
                if (!control.contains(localX, localY) || !control.control().enabled()) continue;
                BubbleClientClickEvent event = new BubbleClientClickEvent(placement.active().spec(), control.control());
                BubbleKubeJSBindings.dispatchClick(event);
                if (event.isCanceled()) return true;
                pressedBubbleId = placement.active().spec().id();
                pressedControlId = control.control().id();
                pressedUntil = System.nanoTime() + 150_000_000L;
                if (placement.active().serverSourced() && minecraft.getNetworkHandler() != null) {
                    BubbleNetwork.sendClickToServer(placement.active().spec().id(), control.control().id());
                } else if (control.control().closeOnPress()) {
                    requestRemoval(placement.active().spec().id(), now);
                }
                return true;
            }
        }
        return false;
    }

    private static boolean requestRemoval(String id, long now) {
        boolean changed = PENDING.removeIf(queued -> queued.spec().id().equals(id));
        for (ActiveBubble active : ACTIVE) {
            if (active.spec().id().equals(id)) {
                active.beginClosing(now);
                changed = true;
            }
        }
        ACTIVE.removeIf(active -> active.isClosing() && active.closeDuration() <= 0);
        return changed;
    }

    public static synchronized void clear() {
        ACTIVE.clear();
        PENDING.clear();
        pressedBubbleId = "";
        pressedControlId = "";
        pressedUntil = 0L;
        logicalNow = 0L;
        wallClockNow = 0L;
        clockInitialized = false;
    }

    public static synchronized void clientTick(MinecraftClient client) {
        if (client.world == null) {
            clear();
            return;
        }
        animationNow(client.isPaused());
    }

    private static void playSound(BubbleSpec spec) {
        if (spec.sound().isBlank() || spec.soundVolume() <= 0.0F) {
            return;
        }

        Identifier soundId = parseResource(spec.sound());
        if (soundId == null) {
            return;
        }

        SoundEvent sound = Registries.SOUND_EVENT.getOrEmpty(soundId).orElse(null);
        if (sound != null) {
            MinecraftClient.getInstance().getSoundManager().play(
                    PositionedSoundInstance.master(sound, spec.soundVolume(), spec.soundPitch()));
        }
    }

    public static void render(DrawContext context, float partialTick) {
        render(context, partialTick, null);
    }

    public static void render(DrawContext context, float partialTick, BubbleSpec.RenderLayer layer) {
        renderCallbackSeen = true;
        MinecraftClient minecraft = MinecraftClient.getInstance();
        if (minecraft.world == null) {
            clear();
            return;
        }

        int screenWidth = minecraft.getWindow().getScaledWidth();
        int screenHeight = minecraft.getWindow().getScaledHeight();
        TextRenderer textRenderer = minecraft.textRenderer;
        long now = animationNow(minecraft.isPaused());
        List<ActiveBubble> visible = snapshot(now, textRenderer, screenWidth, screenHeight);
        if (layer != null) {
            visible = visible.stream().filter(active -> active.spec().renderLayer() == layer).toList();
        }
        if (visible.isEmpty()) {
            return;
        }

        EnumMap<BubbleSpec.Anchor, Integer> stackOffsets = new EnumMap<>(BubbleSpec.Anchor.class);
        Map<ActiveBubble, Integer> bubbleOffsets = new HashMap<>();
        Map<ActiveBubble, BubbleLayout> layouts = new HashMap<>();
        Map<ActiveBubble, ResolvedIcon> icons = new HashMap<>();
        context.getMatrices().push();
        context.getMatrices().translate(0.0F, 0.0F,
                layer == BubbleSpec.RenderLayer.BELOW_PAUSE ? BELOW_PAUSE_Z : ABOVE_PAUSE_Z);
        for (ActiveBubble active : visible) {
            ResolvedIcon icon = resolveIcon(active.spec());
            BubbleLayout layout = BubbleLayout.create(textRenderer, active.spec(), screenWidth, !icon.isEmpty());
            int stackOffset = stackOffsets.getOrDefault(active.spec().anchor(), 0);
            bubbleOffsets.put(active, stackOffset);
            layouts.put(active, layout);
            icons.put(active, icon);
            stackOffsets.put(active.spec().anchor(), stackOffset + layout.scaledHeight() + SCREEN_MARGIN);
        }
        for (int i = visible.size() - 1; i >= 0; i--) {
            ActiveBubble active = visible.get(i);
            renderBubble(context, textRenderer, active, layouts.get(active), icons.get(active), bubbleOffsets.get(active),
                    screenWidth, screenHeight, now);
        }
        context.getMatrices().pop();
    }

    public static synchronized int activeCount() {
        return ACTIVE.size();
    }

    public static synchronized int pendingCount() {
        return PENDING.size();
    }

    public static boolean renderCallbackSeen() {
        return renderCallbackSeen;
    }

    private static synchronized List<ActiveBubble> snapshot(
            long now,
            TextRenderer textRenderer,
            int screenWidth,
            int screenHeight) {
        ACTIVE.removeIf(active -> active.isClosing()
                ? active.closeAgeTicks(now) >= active.closeDuration()
                : active.spec().duration() != -1 && active.ageTicks(now) >= active.spec().duration());
        promotePending(now, textRenderer, screenWidth, screenHeight);
        return List.copyOf(ACTIVE);
    }

    private static synchronized long animationNow(boolean paused) {
        long wallNow = System.nanoTime();
        if (!clockInitialized) {
            clockInitialized = true;
            logicalNow = wallNow;
        } else {
            logicalNow += Math.max(0L, wallNow - wallClockNow);
        }
        wallClockNow = wallNow;
        return logicalNow;
    }

    private static void promotePending(long now, TextRenderer textRenderer, int screenWidth, int screenHeight) {
        boolean promoted;
        do {
            promoted = false;
            for (QueuedBubble queued : List.copyOf(PENDING)) {
                ActiveBubble candidate = new ActiveBubble(queued.spec(), now, queued.sequence(), queued.serverSourced());
                List<ActiveBubble> trial = new ArrayList<>(ACTIVE);
                trial.add(candidate);
                trial.sort(Comparator.comparingInt((ActiveBubble active) -> active.spec().priority()).reversed()
                        .thenComparingLong(ActiveBubble::sequence));
                if (!fitsCandidateOnScreen(trial, candidate, textRenderer, screenWidth, screenHeight)) {
                    continue;
                }
                PENDING.remove(queued);
                ACTIVE.add(candidate);
                ACTIVE.sort(Comparator.comparingInt((ActiveBubble active) -> active.spec().priority()).reversed()
                        .thenComparingLong(ActiveBubble::sequence));
                playSound(candidate.spec());
                promoted = true;
                break;
            }
        } while (promoted && !PENDING.isEmpty());
    }

    private static boolean fitsCandidateOnScreen(
            List<ActiveBubble> bubbles,
            ActiveBubble candidate,
            TextRenderer textRenderer,
            int screenWidth,
            int screenHeight) {
        EnumMap<BubbleSpec.Anchor, Integer> stackOffsets = new EnumMap<>(BubbleSpec.Anchor.class);
        for (ActiveBubble active : bubbles) {
            ResolvedIcon icon = resolveIcon(active.spec());
            BubbleLayout layout = BubbleLayout.create(textRenderer, active.spec(), screenWidth, !icon.isEmpty());
            int stackOffset = stackOffsets.getOrDefault(active.spec().anchor(), 0);
            float[] target = targetPosition(active.spec(), layout, stackOffset, screenWidth, screenHeight);
            if (active == candidate) {
                return target[0] >= SCREEN_MARGIN && target[1] >= SCREEN_MARGIN
                        && target[0] + layout.scaledWidth() <= screenWidth - SCREEN_MARGIN
                        && target[1] + layout.scaledHeight() <= screenHeight - SCREEN_MARGIN;
            }
            stackOffsets.put(active.spec().anchor(), stackOffset + layout.scaledHeight() + SCREEN_MARGIN);
        }
        return false;
    }

    private static float[] targetPosition(
            BubbleSpec spec,
            BubbleLayout layout,
            int stackOffset,
            int screenWidth,
            int screenHeight) {
        float targetX = switch (spec.anchor()) {
            case TOP_LEFT, CENTER_LEFT, BOTTOM_LEFT -> spec.x();
            case TOP_RIGHT, CENTER_RIGHT, BOTTOM_RIGHT -> screenWidth - layout.scaledWidth() + spec.x();
            case CENTER_TOP, CENTER, CENTER_BOTTOM -> (screenWidth - layout.scaledWidth()) / 2.0F + spec.x();
        };
        float baseY = switch (spec.anchor()) {
            case TOP_LEFT, CENTER_TOP, TOP_RIGHT -> spec.y();
            case BOTTOM_LEFT, CENTER_BOTTOM, BOTTOM_RIGHT -> screenHeight - layout.scaledHeight() - spec.y();
            case CENTER_LEFT, CENTER, CENTER_RIGHT -> (screenHeight - layout.scaledHeight()) / 2.0F + spec.y();
        };
        float minX = SCREEN_MARGIN;
        float maxX = Math.max(minX, screenWidth - layout.scaledWidth() - SCREEN_MARGIN);
        float minY = SCREEN_MARGIN;
        float maxY = Math.max(minY, screenHeight - layout.scaledHeight() - SCREEN_MARGIN);
        baseY = Math.max(minY, Math.min(maxY, baseY));
        float targetY = switch (spec.anchor()) {
            case TOP_LEFT, CENTER_TOP, TOP_RIGHT -> baseY + stackOffset;
            case BOTTOM_LEFT, CENTER_BOTTOM, BOTTOM_RIGHT -> baseY - stackOffset;
            case CENTER_LEFT, CENTER, CENTER_RIGHT -> baseY + stackOffset;
        };
        return new float[] {Math.max(minX, Math.min(maxX, targetX)), targetY};
    }

    private static void renderBubble(
            DrawContext context,
            TextRenderer textRenderer,
            ActiveBubble active,
            BubbleLayout layout,
            ResolvedIcon icon,
            int stackOffset,
            int screenWidth,
            int screenHeight,
            long now) {
        BubbleSpec spec = active.spec();
        double age = active.ageTicks(now);
        float alpha = active.isClosing()
                ? closingAlpha(spec, age, active.closeAgeTicks(now))
                : alpha(spec, age);
        if (alpha <= MIN_RENDER_ALPHA) {
            return;
        }
        float slideEntrance = eased(Math.min(1.0F, spec.slideIn() <= 0 ? 1.0F : (float) (age / spec.slideIn())));

        float[] target = targetPosition(spec, layout, stackOffset, screenWidth, screenHeight);
        float targetX = target[0];
        float targetY = target[1];

        float slideDistance = spec.animation() == BubbleSpec.Animation.FADE ? 0.0F
                : (spec.animation() == BubbleSpec.Animation.SLIDE_FROM_LEFT || spec.animation() == BubbleSpec.Animation.SLIDE_FROM_RIGHT
                ? layout.scaledWidth() : layout.scaledHeight()) + SCREEN_MARGIN + 8.0F;
        float slideIn = (1.0F - slideEntrance) * slideDistance;
        float slideOut = (active.isClosing()
                ? closeSlideProgress(spec, active.closeAgeTicks(now))
                : exitSlideProgress(spec, age)) * slideDistance;
        float screenX = targetX;
        float screenY = targetY;
        if (spec.animation() == BubbleSpec.Animation.SLIDE_FROM_LEFT) screenX -= slideIn + slideOut;
        if (spec.animation() == BubbleSpec.Animation.SLIDE_FROM_RIGHT) screenX += slideIn + slideOut;
        if (spec.animation() == BubbleSpec.Animation.SLIDE_FROM_TOP) screenY -= slideIn + slideOut;
        if (spec.animation() == BubbleSpec.Animation.SLIDE_FROM_BOTTOM) screenY += slideIn + slideOut;

        context.getMatrices().push();
        context.getMatrices().translate(screenX, screenY, 0.0F);
        context.getMatrices().scale(spec.scale(), spec.scale(), 1.0F);
        if (!spec.backgroundTexture().isBlank()) {
            Identifier texture = parseResource(spec.backgroundTexture());
            TextureSize textureSize = texture == null ? null : textureSize(texture);
            if (texture == null || textureSize == null) {
                context.fill(0, 0, layout.width(), layout.height(), withAlpha(spec.backgroundColor(), alpha));
                context.getMatrices().pop();
                return;
            }
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
            if (spec.backgroundBorder() > 0) {
                renderNineSlice(context, texture, textureSize, layout.width(), layout.height(),
                        spec.backgroundBorder(), spec.backgroundGuide());
            } else {
                context.drawTexture(texture, 0, 0, 0, 0, layout.width(), layout.height(), textureSize.width(), textureSize.height());
            }
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        } else {
            context.fill(0, 0, layout.width(), layout.height(), withAlpha(spec.backgroundColor(), alpha));
        }

        context.draw();

        if (!icon.isEmpty()) {
            int iconY = spec.padding() + Math.max(0,
                    (layout.height() - spec.padding() * 2 - layout.iconSize()) / 2);
            context.getMatrices().push();
            context.getMatrices().translate(spec.padding() + spec.iconOffsetX(),
                    iconY + spec.iconOffsetY(), 0.0F);
            float iconScale = layout.iconSize() / 16.0F;
            context.getMatrices().scale(iconScale, iconScale, 1.0F);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
            if (icon.type() == BubbleSpec.IconType.ITEM) {
                context.drawItem(icon.itemStack(), 0, 0);
            } else if (icon.type() == BubbleSpec.IconType.TEXTURE) {
                int iconWidth = icon.textureSize().width();
                int iconHeight = icon.textureSize().height();
                float ratio = iconWidth / (float) Math.max(1, iconHeight);
                int drawWidth = ratio >= 1.0F ? layout.iconSize() : Math.max(1, Math.round(layout.iconSize() * ratio));
                int drawHeight = ratio <= 1.0F ? layout.iconSize() : Math.max(1, Math.round(layout.iconSize() / ratio));
                int drawX = (layout.iconSize() - drawWidth) / 2;
                int drawY = (layout.iconSize() - drawHeight) / 2;
                context.drawTexture(icon.texture(), drawX, drawY, 0, 0, drawWidth, drawHeight, iconWidth, iconHeight);
            }
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            context.getMatrices().pop();
            context.draw();
        }

        int textY = spec.padding() + spec.textOffsetY();
        for (int lineIndex = 0; lineIndex < layout.lines().size(); lineIndex++) {
            StyledLine line = layout.lines().get(lineIndex);
            int lineWidth = line.width(textRenderer);
            int textX = switch (spec.textAlignment()) {
                case LEFT -> layout.textStartX();
                case CENTER -> layout.textStartX() + (layout.textAreaWidth() - lineWidth) / 2;
                case RIGHT -> layout.textStartX() + layout.textAreaWidth() - lineWidth;
            };
            int textAreaEnd = layout.textStartX() + layout.textAreaWidth();
            textX = Math.max(layout.textStartX(), Math.min(textAreaEnd - lineWidth, textX));
            int runX = textX + spec.textOffsetX();
            for (StyledRun run : line.runs()) {
                context.getMatrices().push();
                context.getMatrices().translate(runX, textY, 0.0F);
                context.getMatrices().scale(run.part().scale(), run.part().scale(), 1.0F);
                context.drawText(textRenderer, run.text(), 0, 0,
                        withAlpha(run.part().color(), alpha), run.part().shadow());
                context.getMatrices().pop();
                runX += Math.round(textRenderer.getWidth(run.text()) * run.part().scale());
            }
            textY += line.height(textRenderer);
            if (lineIndex + 1 < layout.lines().size()) {
                textY += spec.lineSpacing();
            }
        }
        renderControls(MinecraftClient.getInstance(), context, textRenderer, spec, layout, alpha, targetX, targetY);
        context.draw();
        context.getMatrices().pop();
    }

    private static void renderControls(
            MinecraftClient minecraft, DrawContext context, TextRenderer textRenderer,
            BubbleSpec spec, BubbleLayout layout, float alpha, float screenX, float screenY) {
        if (layout.controls().isEmpty()) return;
        boolean interactive = minecraft.currentScreen != null;
        for (ControlPlacement placement : layout.controls()) {
            BubbleControl control = placement.control();
            BubbleControlStyle style = spec.controls().style(control.style());
            BubbleControlStyle.InteractionState interaction = !control.enabled()
                    ? BubbleControlStyle.InteractionState.DISABLED
                    : BubbleControlStyle.InteractionState.NORMAL;
            if (interactive) {
                double mouseX = minecraft.mouse.getX() * minecraft.getWindow().getScaledWidth()
                        / Math.max(1.0D, minecraft.getWindow().getWidth());
                double mouseY = minecraft.mouse.getY() * minecraft.getWindow().getScaledHeight()
                        / Math.max(1.0D, minecraft.getWindow().getHeight());
                double localX = (mouseX - screenX) / spec.scale();
                double localY = (mouseY - screenY) / spec.scale();
                if (placement.contains(localX, localY)) {
                    interaction = isPressed(control, spec)
                            ? BubbleControlStyle.InteractionState.PRESSED
                            : BubbleControlStyle.InteractionState.HOVER;
                }
            }
            BubbleControlStyle.State state = style.state(interaction);
            Identifier texture = parseResource(state.backgroundTexture());
            boolean drawn = texture != null && textureSize(texture) != null;
            if (drawn) {
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
                if (state.backgroundBorder() > 0) {
                    renderNineSlice(context, texture, textureSize(texture), placement.width(), placement.height(),
                            state.backgroundBorder(), state.backgroundGuide());
                } else {
                    context.drawTexture(texture, placement.x(), placement.y(), 0, 0,
                            placement.width(), placement.height(), textureSize(texture).width(), textureSize(texture).height());
                }
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            } else {
                context.fill(placement.x(), placement.y(), placement.x() + placement.width(),
                        placement.y() + placement.height(), withAlpha(state.backgroundColor(), alpha));
            }

            Text label = Text.literal(control.text() == null ? "" : control.text()).setStyle(
                    Style.EMPTY.withColor(TextColor.fromRgb(state.textColor() & 0x00FFFFFF))
                            .withBold(state.bold()).withItalic(state.italic()).withUnderline(state.underlined())
                            .withStrikethrough(state.strikethrough()).withObfuscated(state.obfuscated()));
            int labelWidth = Math.round(textRenderer.getWidth(label) * state.scale());
            int labelHeight = Math.max(9, Math.round(9.0F * state.scale()));
            int labelX = placement.x() + Math.max(0, (placement.width() - labelWidth) / 2);
            int labelY = placement.y() + Math.max(0, (placement.height() - labelHeight) / 2);
            context.getMatrices().push();
            context.getMatrices().translate(labelX, labelY, 0.0F);
            context.getMatrices().scale(state.scale(), state.scale(), 1.0F);
            context.drawText(textRenderer, label, 0, 0, withAlpha(state.textColor(), alpha), state.shadow());
            context.getMatrices().pop();
        }
    }

    private static boolean isPressed(BubbleControl control, BubbleSpec spec) {
        return System.nanoTime() < pressedUntil
                && pressedBubbleId.equals(spec.id()) && pressedControlId.equals(control.id());
    }

    private static void renderNineSlice(
            DrawContext context,
            Identifier texture,
            TextureSize textureSize,
            int width,
            int height,
            int requestedBorder,
            int requestedGuide) {
        int sourceBorder = Math.min(requestedBorder, Math.min(textureSize.width() / 2, textureSize.height() / 2));
        int sourceGuide = Math.min(requestedGuide, Math.min(
                Math.max(0, (textureSize.width() - sourceBorder * 2) / 2),
                Math.max(0, (textureSize.height() - sourceBorder * 2) / 2)));
        int destinationBorder = Math.min(sourceBorder, Math.min(width / 2, height / 2));
        int sourceCenterWidth = textureSize.width() - sourceBorder * 2 - sourceGuide * 2;
        int sourceCenterHeight = textureSize.height() - sourceBorder * 2 - sourceGuide * 2;
        if (sourceBorder <= 0 || destinationBorder <= 0 || sourceCenterWidth <= 0 || sourceCenterHeight <= 0) {
            context.drawTexture(texture, 0, 0, 0, 0, width, height, textureSize.width(), textureSize.height());
            return;
        }

        int destinationCenterWidth = width - destinationBorder * 2;
        int destinationCenterHeight = height - destinationBorder * 2;
        int sourceCenterStart = sourceBorder + sourceGuide;
        int sourceRightStart = textureSize.width() - sourceBorder;
        int sourceBottomStart = textureSize.height() - sourceBorder;

        drawPart(context, texture, 0, 0, destinationBorder, destinationBorder,
                0, 0, sourceBorder, sourceBorder, textureSize);
        drawPart(context, texture, destinationBorder, 0, destinationCenterWidth, destinationBorder,
                sourceCenterStart, 0, sourceCenterWidth, sourceBorder, textureSize);
        drawPart(context, texture, width - destinationBorder, 0, destinationBorder, destinationBorder,
                sourceRightStart, 0, sourceBorder, sourceBorder, textureSize);

        drawPart(context, texture, 0, destinationBorder, destinationBorder, destinationCenterHeight,
                0, sourceCenterStart, sourceBorder, sourceCenterHeight, textureSize);
        drawPart(context, texture, destinationBorder, destinationBorder, destinationCenterWidth, destinationCenterHeight,
                sourceCenterStart, sourceCenterStart, sourceCenterWidth, sourceCenterHeight, textureSize);
        drawPart(context, texture, width - destinationBorder, destinationBorder, destinationBorder, destinationCenterHeight,
                sourceRightStart, sourceCenterStart, sourceBorder, sourceCenterHeight, textureSize);

        drawPart(context, texture, 0, height - destinationBorder, destinationBorder, destinationBorder,
                0, sourceBottomStart, sourceBorder, sourceBorder, textureSize);
        drawPart(context, texture, destinationBorder, height - destinationBorder, destinationCenterWidth, destinationBorder,
                sourceCenterStart, sourceBottomStart, sourceCenterWidth, sourceBorder, textureSize);
        drawPart(context, texture, width - destinationBorder, height - destinationBorder, destinationBorder, destinationBorder,
                sourceRightStart, sourceBottomStart, sourceBorder, sourceBorder, textureSize);
    }

    private static void drawPart(
            DrawContext context,
            Identifier texture,
            int destinationX,
            int destinationY,
            int destinationWidth,
            int destinationHeight,
            int sourceX,
            int sourceY,
            int sourceWidth,
            int sourceHeight,
            TextureSize textureSize) {
        if (destinationWidth <= 0 || destinationHeight <= 0 || sourceWidth <= 0 || sourceHeight <= 0) {
            return;
        }
        context.drawTexture(texture, destinationX, destinationY, destinationWidth, destinationHeight,
                sourceX, sourceY, sourceWidth, sourceHeight,
                textureSize.width(), textureSize.height());
    }

    private static TextureSize textureSize(Identifier texture) {
        if (TEXTURE_SIZES.containsKey(texture)) {
            return TEXTURE_SIZES.get(texture);
        }

        TextureSize size = null;
        try {
            var resource = MinecraftClient.getInstance().getResourceManager().getResource(texture);
            if (resource.isPresent()) {
                try (InputStream inputStream = resource.get().getInputStream(); NativeImage image = NativeImage.read(inputStream)) {
                    size = new TextureSize(image.getWidth(), image.getHeight());
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Fall back to the regular background color when a texture cannot be decoded.
        }
        TEXTURE_SIZES.put(texture, size);
        return size;
    }

    private static ResolvedIcon resolveIcon(BubbleSpec spec) {
        if (spec.iconId().isBlank() || spec.iconType() == BubbleSpec.IconType.NONE) {
            return ResolvedIcon.EMPTY;
        }
        String rawIcon = spec.iconId();
        int serializedStackIndex = rawIcon.indexOf("||");
        String itemId = serializedStackIndex >= 0 ? rawIcon.substring(0, serializedStackIndex) : rawIcon;
        Identifier id = parseResource(itemId);
        if (id == null) {
            return ResolvedIcon.EMPTY;
        }
        if (spec.iconType() != BubbleSpec.IconType.TEXTURE) {
            ItemStack stack = ICON_STACKS.computeIfAbsent(rawIcon, BubbleOverlay::parseIconStack);
            if (!stack.isEmpty()) {
                return new ResolvedIcon(BubbleSpec.IconType.ITEM, stack, null, null);
            }
        }
        if (spec.iconType() != BubbleSpec.IconType.ITEM) {
            TextureSize size = textureSize(id);
            if (size != null) {
                return new ResolvedIcon(BubbleSpec.IconType.TEXTURE, ItemStack.EMPTY, id, size);
            }
        }
        return ResolvedIcon.EMPTY;
    }

    /** Rebuilds an FTB icon from its component-aware ItemStack data. */
    private static ItemStack parseIconStack(String rawIcon) {
        int serializedStackIndex = rawIcon.indexOf("||");
        String itemId = serializedStackIndex >= 0 ? rawIcon.substring(0, serializedStackIndex) : rawIcon;
        Identifier id = parseResource(itemId);
        if (id == null) return ItemStack.EMPTY;
        ItemStack fallback = Registries.ITEM.getOrEmpty(id).map(ItemStack::new).orElse(ItemStack.EMPTY);
        if (fallback.isEmpty() || serializedStackIndex < 0) return fallback;
        var world = MinecraftClient.getInstance().world;
        if (world == null) return fallback;
        try {
            NbtCompound encoded = StringNbtReader.parse(rawIcon.substring(serializedStackIndex + 2));
            ItemStack decoded = ItemStack.fromNbt(world.getRegistryManager(), encoded).orElse(ItemStack.EMPTY);
            if (!decoded.isEmpty() && Registries.ITEM.getId(decoded.getItem()).equals(id)) return decoded;
        } catch (CommandSyntaxException | RuntimeException ignored) {
            // Keep the plain item if the optional component data cannot be parsed.
        }
        return fallback;
    }

    private static Identifier parseResource(String value) {
        try {
            return Identifier.tryParse(value);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static float alpha(BubbleSpec spec, double age) {
        float fadeIn = fadeInProgress(spec, age);
        if (spec.duration() == -1) {
            return fadeIn;
        }
        double fadeOutStart = Math.max(0, spec.duration() - spec.fadeOut());
        float fadeOut = spec.fadeOut() <= 0 || age < fadeOutStart ? 1.0F : Math.min(1.0F, (float) ((spec.duration() - age) / spec.fadeOut()));
        return Math.max(0.0F, Math.min(1.0F, Math.min(fadeIn, fadeOut)));
    }

    private static float closingAlpha(BubbleSpec spec, double age, double closeAge) {
        float fadeIn = fadeInProgress(spec, age);
        float fadeOut = spec.fadeOut() <= 0
                ? 1.0F
                : Math.max(0.0F, 1.0F - Math.min(1.0F, (float) (closeAge / spec.fadeOut())));
        return Math.max(0.0F, Math.min(1.0F, fadeIn * fadeOut));
    }

    private static float fadeInProgress(BubbleSpec spec, double age) {
        return spec.fadeIn() <= 0 ? 1.0F : Math.min(1.0F, (float) (age / spec.fadeIn()));
    }

    private static float exitSlideProgress(BubbleSpec spec, double age) {
        if (spec.duration() == -1 || spec.slideOut() <= 0) {
            return 0.0F;
        }

        double slideOutStart = Math.max(0, spec.duration() - spec.slideOut());
        if (age <= slideOutStart) {
            return 0.0F;
        }
        return eased(Math.min(1.0F, (float) ((age - slideOutStart) / spec.slideOut())));
    }

    private static float closeSlideProgress(BubbleSpec spec, double closeAge) {
        if (spec.slideOut() <= 0) {
            return 0.0F;
        }
        return eased(Math.min(1.0F, (float) (closeAge / spec.slideOut())));
    }

    private static float eased(float progress) {
        float inverse = 1.0F - progress;
        return 1.0F - inverse * inverse * inverse;
    }

    private static int withAlpha(int argb, float opacity) {
        int alpha = Math.round(((argb >>> 24) & 0xFF) * opacity);
        return (alpha << 24) | (argb & 0x00FFFFFF);
    }

    private static final class ActiveBubble {
        private final BubbleSpec spec;
        private final long createdAt;
        private final long sequence;
        private final boolean serverSourced;
        private long closingAt = NOT_CLOSING;

        private ActiveBubble(BubbleSpec spec, long createdAt, long sequence, boolean serverSourced) {
            this.spec = spec;
            this.createdAt = createdAt;
            this.sequence = sequence;
            this.serverSourced = serverSourced;
        }

        private BubbleSpec spec() {
            return spec;
        }

        private boolean serverSourced() {
            return serverSourced;
        }

        private long sequence() {
            return sequence;
        }

        private double ageTicks(long now) {
            return (now - createdAt) / 50_000_000.0D;
        }

        private boolean isClosing() {
            return closingAt != NOT_CLOSING;
        }

        private void beginClosing(long now) {
            if (!isClosing()) {
                closingAt = now;
            }
        }

        private double closeAgeTicks(long now) {
            return isClosing() ? (now - closingAt) / 50_000_000.0D : 0.0D;
        }

        private int closeDuration() {
            return spec.animation() == BubbleSpec.Animation.FADE
                    ? spec.fadeOut()
                    : Math.max(spec.fadeOut(), spec.slideOut());
        }
    }

    private record QueuedBubble(BubbleSpec spec, long sequence, boolean serverSourced) {
    }

    private record TextureSize(int width, int height) {
    }

    private record ResolvedIcon(
            BubbleSpec.IconType type,
            ItemStack itemStack,
            Identifier texture,
            TextureSize textureSize) {
        private static final ResolvedIcon EMPTY =
                new ResolvedIcon(BubbleSpec.IconType.NONE, ItemStack.EMPTY, null, null);

        private boolean isEmpty() {
            return type == BubbleSpec.IconType.NONE;
        }
    }

    private static final class BubbleLayout {
        private final List<StyledLine> lines;
        private final int width;
        private final int height;
        private final int scaledWidth;
        private final int scaledHeight;
        private final int iconSize;
        private final int textStartX;
        private final int textAreaWidth;
        private final int bodyHeight;
        private final List<ControlPlacement> controls;

        private BubbleLayout(
                List<StyledLine> lines,
                int width,
                int height,
                float scale,
                int iconSize,
                int textStartX,
                int textAreaWidth,
                int bodyHeight,
                List<ControlPlacement> controls) {
            this.lines = lines;
            this.width = width;
            this.height = height;
            this.scaledWidth = Math.round(width * scale);
            this.scaledHeight = Math.round(height * scale);
            this.iconSize = iconSize;
            this.textStartX = textStartX;
            this.textAreaWidth = textAreaWidth;
            this.bodyHeight = bodyHeight;
            this.controls = List.copyOf(controls);
        }

        private List<StyledLine> lines() { return lines; }
        private int width() { return width; }
        private int height() { return height; }
        private int scaledWidth() { return scaledWidth; }
        private int scaledHeight() { return scaledHeight; }
        private int iconSize() { return iconSize; }
        private int textStartX() { return textStartX; }
        private int textAreaWidth() { return textAreaWidth; }
        private List<ControlPlacement> controls() { return controls; }

        private static BubbleLayout create(TextRenderer textRenderer, BubbleSpec spec, int screenWidth, boolean hasIcon) {
            int maxWidth = Math.min(spec.maxWidth(), Math.max(40, screenWidth - SCREEN_MARGIN * 2));
            int iconWidth = hasIcon ? spec.iconSize() + spec.iconGap() : 0;
            int contentWidth = spec.width() > 0
                    ? Math.max(1, spec.width() - spec.padding() * 2 - iconWidth)
                    : Math.max(1, maxWidth - spec.padding() * 2 - iconWidth);
            List<StyledLine> lines = layoutText(textRenderer, spec, contentWidth);
            int measuredWidth = lines.stream().mapToInt(line -> line.width(textRenderer)).max().orElse(0);
            int controlsWidth = controlsWidth(textRenderer, spec, maxWidth);
            int width = spec.width() > 0
                    ? spec.width()
                    : Math.max(autoWidth(measuredWidth, spec.padding(), iconWidth, maxWidth, spec.scale()),
                    Math.min(maxWidth, controlsWidth + spec.padding() * 2));
            int lineSpacingHeight = Math.max(0, lines.size() - 1) * spec.lineSpacing();
            int bodyHeight = Math.max(Math.max(9, lines.stream().mapToInt(line -> line.height(textRenderer)).sum()
                    + lineSpacingHeight), hasIcon ? spec.iconSize() : 0);
            List<ControlPlacement> controls = layoutControls(textRenderer, spec, width, bodyHeight);
            int controlsHeight = controls.isEmpty() ? 0
                    : controls.stream().mapToInt(control -> control.y() + control.height()).max().orElse(0)
                    - (spec.padding() + bodyHeight);
            int minimumHeight = spec.padding() * 2 + bodyHeight + controlsHeight;
            int height = spec.height() > 0 ? Math.max(spec.height(), minimumHeight) : minimumHeight;
            int textStartX = spec.padding() + iconWidth;
            int textAreaWidth = Math.max(1, width - spec.padding() - textStartX);
            return new BubbleLayout(lines, width, height, spec.scale(), hasIcon ? spec.iconSize() : 0,
                    textStartX, textAreaWidth, bodyHeight, controls);
        }

        private static int controlsWidth(TextRenderer textRenderer, BubbleSpec spec, int maxWidth) {
            if (spec.controls().isEmpty()) return 0;
            if (spec.controls().layout() == BubbleControls.Layout.VERTICAL) {
                return spec.controls().items().stream()
                        .mapToInt(control -> controlWidth(textRenderer, spec.controls(), control)).max().orElse(0);
            }
            int width = 0;
            for (int index = 0; index < spec.controls().items().size(); index++) {
                if (index > 0) width += spec.controls().gap();
                width += controlWidth(textRenderer, spec.controls(), spec.controls().items().get(index));
            }
            return Math.min(maxWidth, width);
        }

        private static List<ControlPlacement> layoutControls(
                TextRenderer textRenderer, BubbleSpec spec, int width, int bodyHeight) {
            if (spec.controls().isEmpty()) return List.of();
            int available = Math.max(1, width - spec.padding() * 2);
            List<List<ControlSize>> rows = new ArrayList<>();
            List<ControlSize> row = new ArrayList<>();
            if (spec.controls().layout() == BubbleControls.Layout.VERTICAL) {
                for (BubbleControl control : spec.controls().items()) {
                    rows.add(List.of(new ControlSize(control,
                            Math.min(available, controlWidth(textRenderer, spec.controls(), control)),
                            controlHeight(spec.controls(), control))));
                }
            } else {
                int rowWidth = 0;
                for (BubbleControl control : spec.controls().items()) {
                    int itemWidth = Math.min(available, controlWidth(textRenderer, spec.controls(), control));
                    int required = row.isEmpty() ? itemWidth : rowWidth + spec.controls().gap() + itemWidth;
                    if (!row.isEmpty() && required > available) {
                        rows.add(row);
                        row = new ArrayList<>();
                        rowWidth = 0;
                    }
                    row.add(new ControlSize(control, itemWidth, controlHeight(spec.controls(), control)));
                    rowWidth = row.size() == 1 ? itemWidth : rowWidth + spec.controls().gap() + itemWidth;
                }
                if (!row.isEmpty()) rows.add(row);
            }

            List<ControlPlacement> result = new ArrayList<>();
            int y = spec.padding() + bodyHeight + (rows.isEmpty() ? 0 : spec.controls().gap());
            for (List<ControlSize> controls : rows) {
                int rowWidth = controls.stream().mapToInt(ControlSize::width).sum()
                        + Math.max(0, controls.size() - 1) * spec.controls().gap();
                int x = switch (spec.controls().alignment()) {
                    case LEFT -> spec.padding();
                    case CENTER -> spec.padding() + Math.max(0, (available - rowWidth) / 2);
                    case RIGHT -> spec.padding() + Math.max(0, available - rowWidth);
                };
                int rowHeight = controls.stream().mapToInt(ControlSize::height).max().orElse(0);
                for (ControlSize control : controls) {
                    result.add(new ControlPlacement(control.control(), x, y, control.width(), control.height()));
                    x += control.width() + spec.controls().gap();
                }
                y += rowHeight + spec.controls().gap();
            }
            return result;
        }

        private static int controlWidth(TextRenderer textRenderer, BubbleControls controls, BubbleControl control) {
            BubbleControlStyle.State state = controls.style(control.style()).normal();
            int textWidth = Math.round(textRenderer.getWidth(controlText(control.text(), state)) * state.scale());
            return control.width() > 0 ? control.width() : Math.max(40, textWidth + state.padding() * 2);
        }

        private static int controlHeight(BubbleControls controls, BubbleControl control) {
            BubbleControlStyle.State state = controls.style(control.style()).normal();
            int automatic = Math.max(BubbleControl.DEFAULT_HEIGHT,
                    Math.round(9.0F * state.scale()) + state.padding() * 2);
            return control.height() > 0 ? control.height() : automatic;
        }

        private static Text controlText(String value, BubbleControlStyle.State state) {
            return Text.literal(value == null ? "" : value).setStyle(
                    Style.EMPTY.withColor(TextColor.fromRgb(state.textColor() & 0x00FFFFFF))
                            .withBold(state.bold()).withItalic(state.italic())
                            .withUnderline(state.underlined()).withStrikethrough(state.strikethrough())
                            .withObfuscated(state.obfuscated()));
        }

        private static List<StyledLine> layoutText(TextRenderer renderer, BubbleSpec spec, int contentWidth) {
            List<StyledLine> lines = new ArrayList<>();
            StyledLine current = new StyledLine();
            for (BubbleSpec.TextPart part : spec.textParts()) {
                String[] explicitLines = part.text().split("\\R", -1);
                for (int index = 0; index < explicitLines.length; index++) {
                    current = appendWrapped(renderer, current, part, explicitLines[index], contentWidth, lines);
                    if (index < explicitLines.length - 1) {
                        lines.add(current);
                        current = new StyledLine();
                    }
                }
            }
            if (!current.runs().isEmpty() || lines.isEmpty()) {
                lines.add(current);
            }
            return lines;
        }

        private static StyledLine appendWrapped(
                TextRenderer renderer,
                StyledLine current,
                BubbleSpec.TextPart part,
                String value,
                int contentWidth,
                List<StyledLine> lines) {
            int offset = 0;
            while (offset < value.length()) {
                int available = contentWidth - current.width(renderer);
                if (available <= 0 && !current.runs().isEmpty()) {
                    lines.add(current);
                    current = new StyledLine();
                    available = contentWidth;
                }
                int fit = fittingLength(renderer, value, offset, available, part);
                if (fit <= 0) {
                    if (!current.runs().isEmpty()) {
                        lines.add(current);
                        current = new StyledLine();
                        continue;
                    }
                    fit = 1;
                }
                int end = Math.min(value.length(), offset + fit);
                if (end < value.length()) {
                    int space = value.lastIndexOf(' ', end - 1);
                    if (space > offset) {
                        end = space;
                    }
                }
                String chunk = value.substring(offset, end);
                if (!chunk.isEmpty()) {
                    current.runs().add(new StyledRun(part, styledText(part, chunk)));
                }
                offset = end;
                while (offset < value.length() && value.charAt(offset) == ' ') {
                    offset++;
                }
            }
            return current;
        }

        private static int fittingLength(TextRenderer renderer, String value, int start, int available, BubbleSpec.TextPart part) {
            int low = 0;
            int high = value.length() - start;
            while (low < high) {
                int middle = (low + high + 1) / 2;
                Text candidate = styledText(part, value.substring(start, start + middle));
                if (Math.round(renderer.getWidth(candidate) * part.scale()) <= available) {
                    low = middle;
                } else {
                    high = middle - 1;
                }
            }
            return low;
        }

        private static Text styledText(BubbleSpec.TextPart part, String text) {
            Style style = Style.EMPTY.withColor(TextColor.fromRgb(part.color() & 0x00FFFFFF))
                    .withBold(part.bold())
                    .withItalic(part.italic())
                    .withUnderline(part.underlined())
                    .withStrikethrough(part.strikethrough())
                    .withObfuscated(part.obfuscated());
            return Text.literal(text).setStyle(style);
        }

        private static int autoWidth(int measuredWidth, int padding, int iconWidth, int maxWidth, float scale) {
            int contentWidth = measuredWidth + padding * 2 + iconWidth;
            int logicalWidth = Math.max(80, contentWidth);
            int requiredDisplayWidth = (int) Math.ceil(contentWidth * scale);
            while (logicalWidth < maxWidth && Math.round(logicalWidth * scale) < requiredDisplayWidth) {
                logicalWidth++;
            }
            return Math.min(maxWidth, logicalWidth);
        }
    }

    private static final class StyledLine {
        private final List<StyledRun> runs = new ArrayList<>();

        private List<StyledRun> runs() {
            return runs;
        }

        private int width(TextRenderer renderer) {
            return runs.stream().mapToInt(run -> Math.round(renderer.getWidth(run.text()) * run.part().scale())).sum();
        }

        private int height(TextRenderer renderer) {
            return Math.max(9, runs.stream().mapToInt(run -> Math.round(9.0F * run.part().scale())).max().orElse(9));
        }
    }

    private record StyledRun(BubbleSpec.TextPart part, Text text) {
    }

    private record ControlSize(BubbleControl control, int width, int height) {
    }

    private record ControlPlacement(BubbleControl control, int x, int y, int width, int height) {
        private boolean contains(double localX, double localY) {
            return localX >= x && localX < x + width && localY >= y && localY < y + height;
        }
    }

    private record RenderBubble(
            ActiveBubble active,
            BubbleLayout layout,
            ResolvedIcon icon,
            int stackOffset,
            float targetX,
            float targetY) {
    }

    private static List<RenderBubble> buildPlacements(
            List<ActiveBubble> bubbles, TextRenderer textRenderer, int screenWidth, int screenHeight) {
        EnumMap<BubbleSpec.Anchor, Integer> stackOffsets = new EnumMap<>(BubbleSpec.Anchor.class);
        List<RenderBubble> placements = new ArrayList<>(bubbles.size());
        for (ActiveBubble active : bubbles) {
            ResolvedIcon icon = resolveIcon(active.spec());
            BubbleLayout layout = BubbleLayout.create(textRenderer, active.spec(), screenWidth, !icon.isEmpty());
            int stackOffset = stackOffsets.getOrDefault(active.spec().anchor(), 0);
            float[] target = targetPosition(active.spec(), layout, stackOffset, screenWidth, screenHeight);
            placements.add(new RenderBubble(active, layout, icon, stackOffset, target[0], target[1]));
            stackOffsets.put(active.spec().anchor(), stackOffset + layout.scaledHeight() + SCREEN_MARGIN);
        }
        return placements;
    }
}
