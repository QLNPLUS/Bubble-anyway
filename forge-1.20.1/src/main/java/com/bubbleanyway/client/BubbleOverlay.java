package com.bubbleanyway.client;

import com.bubbleanyway.data.BubbleSpec;
import com.bubbleanyway.data.BubbleControl;
import com.bubbleanyway.data.BubbleControls;
import com.bubbleanyway.data.BubbleControlStyle;
import com.bubbleanyway.network.BubbleNetwork;
import com.bubbleanyway.kubejs.BubbleKubeJSBindings;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraftforge.common.MinecraftForge;

public final class BubbleOverlay {
    private static final int SCREEN_MARGIN = 6;
    private static final float MIN_RENDER_ALPHA = 0.02F;
    private static final float BELOW_PAUSE_Z = -1000.0F;
    private static final float ABOVE_PAUSE_Z = 1000.0F;
    // Item icons are explicitly rendered back into their bubble layer below.
    private static final float BUBBLE_LAYER_STEP = 1.0F;
    private static final long NOT_CLOSING = Long.MIN_VALUE;
    private static final List<ActiveBubble> ACTIVE = new ArrayList<>();
    private static final List<QueuedBubble> PENDING = new ArrayList<>();
    private static final Map<ResourceLocation, TextureSize> TEXTURE_SIZES = new HashMap<>();
    private static final Map<GeneratedTextureKey, PreparedTexture> GENERATED_TEXTURES = new HashMap<>();
    // Keyed by the raw icon string so icons sharing one item ID but differing by NBT stay distinct.
    private static final Map<String, ItemStack> ICON_STACKS = new HashMap<>();
    // Geometry is shared by admission, draw and hit testing. Time-based opacity/motion is not cached.
    private static List<RenderBubble> ordered = List.of(), lower = List.of(), upper = List.of();
    private static boolean dirty = true;
    private static int cachedLineGap = -1;
    private static long epoch, fontRevision;
    private static int viewWidth = -1, viewHeight = -1;
    private static Font nativeFace, styledFace;
    private static float styledScale = 1;
    private static Object density;
    private static double outputScale = 1;
    private static int insetPx, gapPx;
    private static SightplaneSkin.Adapter skin;
    private static long sequence;
    private static long generatedTextureSequence;
    private static long logicalNow;
    private static long wallClockNow;
    private static boolean clockInitialized;
    private static boolean renderCallbackSeen;
    private static String pressedBubbleId = "";
    private static String pressedControlId = "";
    private static long pressedUntil;

    private BubbleOverlay() {
    }

    public static boolean businessNoticesEnabled() { return BubbleAppearance.businessNotices(); }

    public static synchronized boolean enqueue(BubbleSpec spec) {
        return enqueue(spec, false);
    }

    public static synchronized boolean enqueueServer(BubbleSpec spec) {
        return enqueue(spec, true);
    }

    /** Only replace a native message if it could fit on an otherwise empty screen.
     * A full stack can wait; a single oversized message must never disappear into that queue. */
    public static synchronized boolean enqueueBusiness(BubbleSpec spec) {
        var mc=Minecraft.getInstance();
        if (mc.level==null) return false;
        int w=mc.getWindow().getGuiScaledWidth(), h=mc.getWindow().getGuiScaledHeight();
        refreshMetrics(mc.font,w,h);
        var prepared=new Prepared();
        var candidate=new ActiveBubble(spec,0,sequence,false,prepared);
        if (!fitsOnScreen(place(candidate,mc.font,w,h,0),w,h)) return false;
        return enqueuePrepared(spec,false,prepared);
    }

    public static synchronized boolean enqueue(BubbleSpec spec, boolean serverSourced) {
        return enqueuePrepared(spec,serverSourced,new Prepared());
    }

    private static boolean enqueuePrepared(BubbleSpec spec,boolean serverSourced,Prepared prepared) {
        if (Minecraft.getInstance().level == null) {
            return false;
        }
        if (spec.remove()) {
            return requestRemoval(spec.id(), animationNow(Minecraft.getInstance().isPaused()));
        }
        if (spec.replace()) {
            ACTIVE.removeIf(active -> active.spec.id().equals(spec.id()));
            PENDING.removeIf(queued -> queued.spec.id().equals(spec.id()));
        }
        dirty = true;
        var queued = new QueuedBubble(spec, sequence++, serverSourced, prepared);
        int insertion = java.util.Collections.binarySearch(PENDING, queued, QUEUE_ORDER);
        PENDING.add(-insertion - 1, queued);
        // A queued bubble is accepted immediately. Toast integration can cancel the original
        // Toast because the bubble will be promoted when its screen region has room.
        return true;
    }

    public static synchronized boolean handleMouseClick(
            double mouseX,
            double mouseY,
            int button,
            int screenWidth,
            int screenHeight) {
        return handleMouseClick(mouseX, mouseY, button, screenWidth, screenHeight, null);
    }

    public static synchronized boolean handleMouseClick(
            double mouseX,
            double mouseY,
            int button,
            int screenWidth,
            int screenHeight,
            BubbleSpec.RenderLayer layer) {
        if (button != 0 || Minecraft.getInstance().level == null) {
            return false;
        }

        Minecraft minecraft = Minecraft.getInstance();
        // A grabbed mouse in the normal game HUD has no visible cursor. Controls are only
        // interactive while a Screen owns the cursor, such as a menu or inventory screen.
        if (minecraft.screen == null) {
            return false;
        }
        long now = animationNow(minecraft.isPaused());
        List<RenderBubble> placements = placements(now, minecraft.font, screenWidth, screenHeight, layer);
        for (int index = placements.size() - 1; index >= 0; index--) {
            RenderBubble placement = placements.get(index);
            float[] position = screenPosition(placement, now);
            double localX = (mouseX - position[0]) / placement.active.spec.scale();
            double localY = (mouseY - position[1]) / placement.active.spec.scale();
            for (ControlPlacement control : placement.layout.controls) {
                if (!control.contains(localX, localY) || !control.control.enabled()) {
                    continue;
                }

                BubbleClientClickEvent event = new BubbleClientClickEvent(
                        placement.active.spec, control.control);
                boolean canceled = MinecraftForge.EVENT_BUS.post(event);
                BubbleKubeJSBindings.dispatchClick(event);
                if (canceled || event.isCanceled()) {
                    return true;
                }

                pressedBubbleId = placement.active.spec.id();
                pressedControlId = control.control.id();
                pressedUntil = System.nanoTime() + 150_000_000L;
                if (placement.active.serverSourced && minecraft.getConnection() != null) {
                    BubbleNetwork.sendClickToServer(placement.active.spec.id(), control.control.id());
                } else if (control.control.closeOnPress()) {
                    requestRemoval(placement.active.spec.id(), now);
                }
                return true;
            }
        }
        return false;
    }

    private static boolean requestRemoval(String id, long now) {
        boolean changed = PENDING.removeIf(queued -> queued.spec.id().equals(id));
        for (ActiveBubble active : ACTIVE) {
            if (active.spec.id().equals(id)) {
                active.beginClosing(now);
                changed = true;
            }
        }
        dirty |= ACTIVE.removeIf(active -> active.isClosing() && active.closeDuration() <= 0);
        dirty |= changed;
        return changed;
    }

    public static synchronized void clear() {
        ordered = lower = upper = List.of();
        dirty = true;
        ACTIVE.clear();
        PENDING.clear();
        pressedBubbleId = "";
        pressedControlId = "";
        pressedUntil = 0L;
        logicalNow = 0L;
        wallClockNow = 0L;
        clockInitialized = false;
    }

    public static synchronized void clientTick(Minecraft minecraft) {
        if (minecraft.level == null) {
            clear();releaseGlass();
            return;
        }
        animationNow(minecraft.isPaused());
    }

    private static void playSound(BubbleSpec spec) {
        if (spec.sound().isBlank() || spec.soundVolume() <= 0.0F) {
            return;
        }

        ResourceLocation soundId = ResourceLocation.tryParse(spec.sound());
        if (soundId == null) {
            return;
        }

        SoundEvent sound = BuiltInRegistries.SOUND_EVENT.getOptional(soundId).orElse(null);
        if (sound != null) {
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(sound, spec.soundVolume(), spec.soundPitch()));
        }
    }

    public static void renderTop(GuiGraphics graphics, float partialTick, int screenWidth, int screenHeight) {
        renderTop(graphics, partialTick, screenWidth, screenHeight, null);
    }

    public static void renderTop(
            GuiGraphics graphics,
            float partialTick,
            int screenWidth,
            int screenHeight,
            BubbleSpec.RenderLayer layer) {
        renderCallbackSeen = true;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            clear();
            return;
        }

        long now = animationNow(minecraft.isPaused());
        Font font = minecraft.font;
        List<RenderBubble> renderBubbles = placements(now, font, screenWidth, screenHeight, layer);
        if (renderBubbles.isEmpty()) {
            if (layer==null)releaseGlass();
            return;
        }
        // Avoid flushing lower layers for an empty pause pass.
        graphics.flush();
        minecraft.renderBuffers().bufferSource().endBatch();
        RenderSystem.disableDepthTest();
        var currentSkin=SightplaneSkin.current();
        if (currentSkin!=null && currentSkin.glass!=null) {
            if(lastGlass!=null&&lastGlass!=currentSkin.glass)lastGlass.release();
            lastGlass=currentSkin.glass;
            var plates=new ArrayList<BubbleGlass.Plate>(renderBubbles.size());
            var other=new ArrayList<BubbleGlass.Plate>();
            for(var b:renderBubbles){
                var plate=glassPlate(b,now);
                if(plate.alpha()<=MIN_RENDER_ALPHA)continue;
                (b.active.prepared.skin==currentSkin?plates:other).add(plate);
            }
            boolean overlapsLegacy=false;
            for(var a:plates)for(var b:other)if(a.intersects(b))overlapsLegacy=true;
            lastGlass.begin(graphics,currentSkin,plates,screenWidth,screenHeight,overlapsLegacy);
            RenderSystem.disableDepthTest();
        }else releaseGlass();
        float layerZ = layer == BubbleSpec.RenderLayer.BELOW_PAUSE
                ? BELOW_PAUSE_Z
                : ABOVE_PAUSE_Z;
        int layerIndex = 0;
        for (RenderBubble bubble : renderBubbles) {
            renderBubble(minecraft, graphics, bubble.active.prepared.font, bubble,
                    now,
                    layerZ + layerIndex++ * BUBBLE_LAYER_STEP);
        }
        flushBubble(minecraft, graphics);
        RenderSystem.enableDepthTest();
    }

    private static BubbleGlass lastGlass;
    private static void releaseGlass(){if(lastGlass!=null){lastGlass.release();lastGlass=null;}}
    private static BubbleGlass.Plate glassPlate(RenderBubble placement,long now){
        var active=placement.active;var spec=active.spec;
        double age=active.ageTicks(now);
        float opacity=active.isClosing()?closingAlpha(spec,age,active.closeAgeTicks(now)):alpha(spec,age);
        float[] pos=screenPosition(placement,now);
        return new BubbleGlass.Plate(pos[0],pos[1],placement.layout.width*spec.scale(),placement.layout.height*spec.scale(),opacity);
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

    private static void refreshMetrics(Font font,int width,int height) {
        int nextGap = com.bubbleanyway.config.BubbleClientConfig.lineGap();
        if (cachedLineGap != nextGap) { cachedLineGap=nextGap; dirty=true; epoch++; }
        var nextSkin = SightplaneSkin.current();
        Font themed = nextSkin == null ? font : nextSkin.font(font);
        float scale = nextSkin == null ? 1 : nextSkin.textScale();
        Object nextDensity=nextSkin==null?null:nextSkin.density();
        double pixelsPerUnit=Minecraft.getInstance().getWindow().getGuiScale();
        long rev = nextSkin == null ? 0 : nextSkin.revision();
        if (width != viewWidth || height != viewHeight || nativeFace != font || skin != nextSkin
                || density!=nextDensity || Double.compare(outputScale,pixelsPerUnit)!=0
                || themed != styledFace || Float.compare(styledScale,scale) != 0 || rev != fontRevision) {
            density=nextDensity; outputScale=pixelsPerUnit;
            if(nextSkin!=null && density!=null){insetPx=nextSkin.metric(density,true); gapPx=nextSkin.metric(density,false);}
            viewWidth=width; viewHeight=height; nativeFace=font; skin=nextSkin;
            styledFace=themed; styledScale=scale; fontRevision=rev; dirty=true; epoch++;
        }
    }

    private static synchronized List<RenderBubble> placements(long now, Font font, int width, int height,
            BubbleSpec.RenderLayer layer) {
        if (ACTIVE.isEmpty() && PENDING.isEmpty()) { ordered=lower=upper=List.of(); return List.of(); }
        refreshMetrics(font,width,height);
        dirty |= ACTIVE.removeIf(active -> active.isClosing()
                ? active.closeAgeTicks(now) >= active.closeDuration()
                : active.spec.duration() != -1 && active.ageTicks(now) >= active.spec.duration());
        if (dirty) {
            promotePending(now, font, width, height);
            var draw = buildPlacements(ACTIVE, font, width, height);
            draw.sort(Comparator.comparingInt((RenderBubble b) -> b.active.spec.priority())
                    .thenComparingLong(b -> b.active.sequence));
            var low = new ArrayList<RenderBubble>(); var high = new ArrayList<RenderBubble>();
            for (var b : draw) (b.active.spec.renderLayer()==BubbleSpec.RenderLayer.ABOVE_PAUSE ? high : low).add(b);
            ordered=List.copyOf(draw); lower=List.copyOf(low); upper=List.copyOf(high); dirty=false;
        }
        return layer==null ? ordered : layer==BubbleSpec.RenderLayer.ABOVE_PAUSE ? upper : lower;
    }

    static synchronized void invalidateResources() {
        SightplaneSkin.clearLabels();
        releaseGlass();
        epoch++; dirty=true; nativeFace=null; styledFace=null;
        TEXTURE_SIZES.clear(); ICON_STACKS.clear();
        for (var tex : GENERATED_TEXTURES.values()) Minecraft.getInstance().getTextureManager().release(tex.texture());
        GENERATED_TEXTURES.clear();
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

    private static void promotePending(long now, Font font, int screenWidth, int screenHeight) {
        if (PENDING.isEmpty()) return;
        // Only earlier bubbles at the same anchor can affect this candidate. Waiting entries
        // are visited in priority/sequence order: admitting a later entry cannot make a
        // previously rejected entry fit. Do not rebuild all active rectangles per trial.
        for (var it = PENDING.iterator(); it.hasNext();) {
            QueuedBubble queued = it.next();
            ActiveBubble candidate = new ActiveBubble(queued.spec, now, queued.sequence, queued.serverSourced, queued.prepared);
            int insertion = -java.util.Collections.binarySearch(ACTIVE,candidate,ACTIVE_ORDER)-1;
            int offset=0;
            for (int i=0;i<insertion;i++) {
                var before=ACTIVE.get(i);
                if (before.spec.anchor()==candidate.spec.anchor()) offset+=prepare(before,font,screenWidth).layout.scaledHeight+SCREEN_MARGIN;
            }
            RenderBubble proposed=place(candidate,font,screenWidth,screenHeight,offset);
            if (!fitsOnScreen(proposed,screenWidth,screenHeight)) continue;
            it.remove(); ACTIVE.add(insertion,candidate); playSound(candidate.spec);
        }
    }

    private static final Comparator<QueuedBubble> QUEUE_ORDER =
            Comparator.comparingInt((QueuedBubble queued) -> queued.spec.priority()).reversed()
                    .thenComparingLong(QueuedBubble::sequence);

    private static boolean fitsOnScreen(RenderBubble placement, int screenWidth, int screenHeight) {
        return placement.targetX >= SCREEN_MARGIN
                && placement.targetY >= SCREEN_MARGIN
                && placement.targetX + placement.layout.scaledWidth <= screenWidth - SCREEN_MARGIN
                && placement.targetY + placement.layout.scaledHeight <= screenHeight - SCREEN_MARGIN;
    }

    private static final Comparator<ActiveBubble> ACTIVE_ORDER =
            Comparator.comparingInt((ActiveBubble active) -> active.spec.priority()).reversed()
                    .thenComparingLong(ActiveBubble::sequence);

    private static List<RenderBubble> buildPlacements(
            List<ActiveBubble> bubbles,
            Font font,
            int screenWidth,
            int screenHeight) {
        EnumMap<BubbleSpec.Anchor, Integer> stackOffsets = new EnumMap<>(BubbleSpec.Anchor.class);
        List<RenderBubble> placements = new ArrayList<>(bubbles.size());
        for (ActiveBubble active : bubbles) {
            int offset=stackOffsets.getOrDefault(active.spec.anchor(),0);
            var placed=place(active,font,screenWidth,screenHeight,offset);
            placements.add(placed);
            stackOffsets.put(active.spec.anchor(),offset+placed.layout.scaledHeight+SCREEN_MARGIN);
        }
        return placements;
    }

    private static RenderBubble place(ActiveBubble active,Font font,int screenWidth,int screenHeight,int offset) {
        var p=prepare(active,font,screenWidth);
        float[] target=targetPosition(active.spec,p.layout,offset,screenWidth,screenHeight);
        return new RenderBubble(active,p.layout,p.icon,offset,target[0],target[1]);
    }

    private static Prepared prepare(ActiveBubble active,Font font,int screenWidth) {
        var p = active.prepared;
        if (p.epoch != epoch) {
            p.epoch=epoch; p.skin=skin!=null && SightplaneSkin.standardSurface(active.spec) ? skin : null;
            p.font=p.skin==null?font:styledFace;
            p.icon=resolveIcon(active.spec);
            p.layout=BubbleLayout.create(p.font,active.spec,screenWidth,!p.icon.isEmpty(),
                    p.skin==null?1f:styledScale, p.skin);
            p.bounds=p.skin==null?null:p.skin.bounds(0,0,p.layout.width,p.layout.height);
        }
        return p;
    }

    private static float[] targetPosition(
            BubbleSpec spec,
            BubbleLayout layout,
            int stackOffset,
            int screenWidth,
            int screenHeight) {
        float targetX = switch (spec.anchor()) {
            case TOP_LEFT, CENTER_LEFT, BOTTOM_LEFT -> spec.x();
            case TOP_RIGHT, CENTER_RIGHT, BOTTOM_RIGHT -> screenWidth - layout.scaledWidth + spec.x();
            case CENTER_TOP, CENTER, CENTER_BOTTOM -> (screenWidth - layout.scaledWidth) / 2.0F + spec.x();
        };
        float baseY = switch (spec.anchor()) {
            case TOP_LEFT, CENTER_TOP, TOP_RIGHT -> spec.y();
            case BOTTOM_LEFT, CENTER_BOTTOM, BOTTOM_RIGHT -> screenHeight - layout.scaledHeight - spec.y();
            case CENTER_LEFT, CENTER, CENTER_RIGHT -> (screenHeight - layout.scaledHeight) / 2.0F + spec.y();
        };

        float minX = SCREEN_MARGIN;
        float maxX = Math.max(minX, screenWidth - layout.scaledWidth - SCREEN_MARGIN);
        float minY = SCREEN_MARGIN;
        float maxY = Math.max(minY, screenHeight - layout.scaledHeight - SCREEN_MARGIN);
        targetX = Math.max(minX, Math.min(maxX, targetX));
        baseY = Math.max(minY, Math.min(maxY, baseY));
        float targetY = switch (spec.anchor()) {
            case TOP_LEFT, CENTER_TOP, TOP_RIGHT -> baseY + stackOffset;
            case BOTTOM_LEFT, CENTER_BOTTOM, BOTTOM_RIGHT -> baseY - stackOffset;
            case CENTER_LEFT, CENTER, CENTER_RIGHT -> baseY + stackOffset;
        };
        return new float[] {
                targetX,
                targetY
        };
    }

    private static void renderBubble(
            Minecraft minecraft,
            GuiGraphics graphics,
            Font font,
            RenderBubble placement,
            long now,
            float bubbleZ) {
        ActiveBubble active = placement.active;
        BubbleLayout layout = placement.layout;
        ResolvedIcon icon = placement.icon;
        BubbleSpec spec = active.spec;
        double age = active.ageTicks(now);
        float alpha = active.isClosing()
                ? closingAlpha(spec, age, active.closeAgeTicks(now))
                : alpha(spec, age);
        if (alpha <= MIN_RENDER_ALPHA) {
            return;
        }
        // Motion uses the same geometry as click routing; only animation is time-dependent.

        float[] animatedPosition = screenPosition(placement, now);
        float screenX = animatedPosition[0];
        float screenY = animatedPosition[1];

        var activeSkin=active.prepared.skin;
        if(lastGlass!=null && activeSkin!=null && lastGlass==activeSkin.glass){
            lastGlass.paint(graphics,activeSkin,new BubbleGlass.Plate(screenX,screenY,layout.width*spec.scale(),layout.height*spec.scale(),alpha));
            RenderSystem.disableDepthTest();
        }
        graphics.pose().pushPose();
        graphics.pose().translate(screenX, screenY, bubbleZ);
        graphics.pose().scale(spec.scale(), spec.scale(), 1.0F);
        var material = active.prepared;
        boolean painted = material.skin!=null && material.skin.panel(graphics,material.bounds,layout.width,layout.height,alpha);
        if (!painted && !spec.backgroundTexture().isBlank()) {
            ResourceLocation sourceTexture = ResourceLocation.tryParse(spec.backgroundTexture());
            if (!drawTexture(graphics, sourceTexture, spec.backgroundBorder(), spec.backgroundGuide(),
                    0, 0, layout.width, layout.height, alpha)) {
                graphics.fill(0, 0, layout.width, layout.height, withAlpha(spec.backgroundColor(), alpha));
            }
        } else if (!painted) {
            graphics.fill(0, 0, layout.width, layout.height, withAlpha(spec.backgroundColor(), alpha));
        }

        if (!icon.isEmpty()) {
            int iconY = layout.padding + Math.max(0,
                    (layout.bodyHeight - layout.iconSize) / 2);
            graphics.pose().pushPose();
            graphics.pose().translate(layout.padding + spec.iconOffsetX(),
                    iconY + spec.iconOffsetY(), 0.0F);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
            if (icon.type() == BubbleSpec.IconType.ITEM) {
                float iconScale = layout.iconSize / 16.0F;
                graphics.pose().scale(iconScale, iconScale, 1.0F);
                // A themed fill writes depth at the bubble's base plane. Put the ENTIRE
                // item model in front of it, but behind the next bubble's 1-unit layer.
                // Modify the position matrix only: preserve the model's normal matrix
                // and therefore vanilla GUI lighting. Native texture surfaces stay unchanged.
                if (painted) {
                    graphics.pose().last().pose().translate(0.0F, 0.0F, BubbleItemDepth.PRE_ITEM_Z)
                            .scale(1.0F, 1.0F, BubbleItemDepth.SCALE);
                    // Both flat and 3D models get the normal +150 GUI translation;
                    // Minecraft applies the extra Z argument to 3D models only.
                    graphics.renderItem(icon.itemStack(), 0, 0, 0, 0);
                } else {
                    graphics.renderItem(icon.itemStack(), 0, 0, 0, BubbleItemDepth.CANCEL_GUI_ITEM_Z);
                }
            } else if (icon.type() == BubbleSpec.IconType.TEXTURE) {
                int iconWidth = icon.textureSize().width();
                int iconHeight = icon.textureSize().height();
                float ratio = iconWidth / (float) Math.max(1, iconHeight);
                int drawWidth = ratio >= 1.0F ? layout.iconSize : Math.max(1, Math.round(layout.iconSize * ratio));
                int drawHeight = ratio <= 1.0F ? layout.iconSize : Math.max(1, Math.round(layout.iconSize / ratio));
                int drawX = (layout.iconSize - drawWidth) / 2;
                int drawY = (layout.iconSize - drawHeight) / 2;
                graphics.blit(icon.texture(), drawX, drawY, 0, 0.0F, 0.0F,
                        drawWidth, drawHeight, iconWidth, iconHeight);
            }
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.pose().popPose();
            // Item rendering flushes GuiGraphics internally and restores depth testing.
            // Re-enter the overlay state before drawing this bubble's text.
            RenderSystem.disableDepthTest();
        }

        int textY = layout.padding + spec.textOffsetY();
        for (int lineIndex = 0; lineIndex < layout.lines.size(); lineIndex++) {
            TextLine line = layout.lines.get(lineIndex);
            int lineWidth = line.width();
            int textX = switch (spec.textAlignment()) {
                case LEFT -> layout.textStartX;
                case CENTER -> layout.textStartX + (layout.textAreaWidth - lineWidth) / 2;
                case RIGHT -> layout.textStartX + layout.textAreaWidth - lineWidth;
            };
            int textAreaEnd = layout.textStartX + layout.textAreaWidth;
            textX = Math.max(layout.textStartX, Math.min(textAreaEnd - lineWidth, textX));
            int runX = textX + spec.textOffsetX();
            for (TextRun run : line.runs()) {
                graphics.pose().pushPose();
                graphics.pose().translate(runX, textY, 0.0F);
                graphics.pose().scale(run.scale(), run.scale(), 1.0F);
                graphics.drawString(font, run.component(), 0, 0,
                        withAlpha(run.part().color(), alpha), run.shadow());
                graphics.pose().popPose();
                runX += run.advance();
            }
            textY += line.height();
        }
        renderControls(minecraft, graphics, font, spec, layout, alpha, screenX, screenY);
        // Keep each bubble as one complete render unit. Flushing only here prevents a Screen
        // render from being inserted between this bubble's background, icon, and text.
        flushBubble(minecraft, graphics);
        graphics.pose().popPose();
    }

    private static float[] screenPosition(RenderBubble placement, long now) {
        ActiveBubble active = placement.active;
        BubbleSpec spec = active.spec;
        BubbleLayout layout = placement.layout;
        double age = active.ageTicks(now);
        float slideEntrance = eased(Math.min(1.0F, spec.slideIn() <= 0 ? 1.0F : (float) (age / spec.slideIn())));
        float slideDistance = spec.animation() == BubbleSpec.Animation.FADE ? 0.0F
                : (spec.animation() == BubbleSpec.Animation.SLIDE_FROM_LEFT
                || spec.animation() == BubbleSpec.Animation.SLIDE_FROM_RIGHT
                ? layout.scaledWidth : layout.scaledHeight) + SCREEN_MARGIN + 8.0F;
        float slideIn = (1.0F - slideEntrance) * slideDistance;
        float slideOut = (active.isClosing()
                ? closeSlideProgress(spec, active.closeAgeTicks(now))
                : exitSlideProgress(spec, age)) * slideDistance;
        float screenX = placement.targetX;
        float screenY = placement.targetY;
        if (spec.animation() == BubbleSpec.Animation.SLIDE_FROM_LEFT) screenX -= slideIn + slideOut;
        if (spec.animation() == BubbleSpec.Animation.SLIDE_FROM_RIGHT) screenX += slideIn + slideOut;
        if (spec.animation() == BubbleSpec.Animation.SLIDE_FROM_TOP) screenY -= slideIn + slideOut;
        if (spec.animation() == BubbleSpec.Animation.SLIDE_FROM_BOTTOM) screenY += slideIn + slideOut;
        return new float[]{screenX, screenY};
    }

    private static void renderControls(
            Minecraft minecraft,
            GuiGraphics graphics,
            Font font,
            BubbleSpec spec,
            BubbleLayout layout,
            float alpha,
            float screenX,
            float screenY) {
        if (layout.controls.isEmpty()) {
            return;
        }

        boolean mouseInteractive = minecraft.screen != null;
        double[] mouse = mouseInteractive ? mousePosition(minecraft) : null;
        for (ControlPlacement placement : layout.controls) {
            BubbleControl control = placement.control;
            BubbleControlStyle style = spec.controls().style(control.style());
            BubbleControlStyle.InteractionState interaction = !control.enabled()
                    ? BubbleControlStyle.InteractionState.DISABLED
                    : mouseInteractive && isControlHovered(placement, mouse[0], mouse[1], screenX, screenY, spec.scale())
                    ? (isPressed(control, spec) ? BubbleControlStyle.InteractionState.PRESSED
                    : BubbleControlStyle.InteractionState.HOVER)
                    : BubbleControlStyle.InteractionState.NORMAL;
            BubbleControlStyle.State state = style.state(interaction);

            boolean painted=layout.skin!=null && themeControl(state) &&
                    layout.skin.control(graphics,placement.bounds,control.enabled(),
                            interaction==BubbleControlStyle.InteractionState.HOVER,
                            interaction==BubbleControlStyle.InteractionState.PRESSED,alpha);
            if (!painted && !state.backgroundTexture().isBlank()) {
                ResourceLocation sourceTexture = ResourceLocation.tryParse(state.backgroundTexture());
                if (!drawTexture(graphics, sourceTexture, state.backgroundBorder(), state.backgroundGuide(),
                        placement.x, placement.y, placement.width, placement.height, alpha)) {
                    graphics.fill(placement.x, placement.y, placement.x + placement.width,
                            placement.y + placement.height, withAlpha(state.backgroundColor(), alpha));
                }
            } else if (!painted) {
                graphics.fill(placement.x, placement.y, placement.x + placement.width,
                        placement.y + placement.height, withAlpha(state.backgroundColor(), alpha));
            }

            ControlLabel cachedLabel=placement.labels[interaction.ordinal()];
            Component label=cachedLabel.component();
            float labelScale=cachedLabel.scale();
            int labelWidth=cachedLabel.width();
            int labelHeight=cachedLabel.height();
            if (painted && cachedLabel.sharedWidth() >= 0
                    && layout.skin.label(graphics,label,placement.x + (placement.width-cachedLabel.sharedWidth())/2,
                    placement.y + (placement.height-cachedLabel.cap())/2,cachedLabel.cap(),cachedLabel.limit(),
                    withAlpha(state.textColor(),alpha))) continue;
            int labelX = placement.x + Math.max(0, (placement.width - labelWidth) / 2);
            int labelY = placement.y + Math.max(0, (placement.height - labelHeight) / 2);
            graphics.pose().pushPose();
            graphics.pose().translate(labelX, labelY, 0.0F);
            graphics.pose().scale(labelScale, labelScale, 1.0F);
            graphics.drawString(font, label, 0, 0, withAlpha(state.textColor(), alpha), cachedLabel.shadow());
            graphics.pose().popPose();
        }
    }

    private static boolean themeControl(BubbleControlStyle.State state) {
        return state.backgroundTexture().isBlank()
                    && switch(state.backgroundColor()) {
                        case BubbleControlStyle.DEFAULT_NORMAL_BACKGROUND, BubbleControlStyle.DEFAULT_HOVER_BACKGROUND,
                             BubbleControlStyle.DEFAULT_DISABLED_BACKGROUND, BubbleControlStyle.DEFAULT_PRESSED_BACKGROUND -> true;
                        default -> false;
                    };
    }

    private static boolean isPressed(BubbleControl control, BubbleSpec spec) {
        return System.nanoTime() < pressedUntil
                && pressedBubbleId.equals(spec.id())
                && pressedControlId.equals(control.id());
    }

    private static boolean isControlHovered(
            ControlPlacement placement,
            double mouseX,
            double mouseY,
            float screenX,
            float screenY,
            float scale) {
        return placement.contains((mouseX - screenX) / scale, (mouseY - screenY) / scale);
    }

    private static double[] mousePosition(Minecraft minecraft) {
        var window = minecraft.getWindow();
        double scaleX = window.getWidth() <= 0 ? 1.0D : window.getGuiScaledWidth() / (double) window.getWidth();
        double scaleY = window.getHeight() <= 0 ? 1.0D : window.getGuiScaledHeight() / (double) window.getHeight();
        return new double[]{minecraft.mouseHandler.xpos() * scaleX, minecraft.mouseHandler.ypos() * scaleY};
    }

    private static Component controlComponent(String text, BubbleControlStyle.State state, boolean themed) {
        Style style = Style.EMPTY.withColor(TextColor.fromRgb(state.textColor() & 0x00FFFFFF))
                .withBold(BubbleTextFlow.drawBold(themed, state.bold()))
                .withItalic(state.italic())
                .withUnderlined(state.underlined())
                .withStrikethrough(state.strikethrough())
                .withObfuscated(state.obfuscated());
        return Component.literal(text == null ? "" : text).withStyle(style);
    }

    private static void flushBubble(Minecraft minecraft, GuiGraphics graphics) {
        graphics.flush();
        // GuiGraphics normally owns the same buffer as Minecraft, but explicitly finish both
        // paths so a Screen cannot observe a partially submitted bubble on loader/modded paths.
        var guiBuffer = graphics.bufferSource();
        guiBuffer.endBatch();
        var minecraftBuffer = minecraft.renderBuffers().bufferSource();
        if (minecraftBuffer != guiBuffer) {
            minecraftBuffer.endBatch();
        }
        // Reassert the overlay state after Minecraft's item renderer restores depth testing.
        RenderSystem.disableDepthTest();
    }

    private static PreparedTexture prepareNineSliceTexture(
            ResourceLocation sourceTexture,
            TextureSize sourceSize,
            int requestedBorder,
            int requestedGuide,
            int targetWidth,
            int targetHeight) {
        if (requestedBorder <= 0) {
            return new PreparedTexture(sourceTexture, sourceSize, 0);
        }

        int sourceBorder = Math.min(requestedBorder, Math.min(sourceSize.width / 2, sourceSize.height / 2));
        int sourceGuide = Math.min(requestedGuide, Math.min(
                Math.max(0, (sourceSize.width - sourceBorder * 2) / 2),
                Math.max(0, (sourceSize.height - sourceBorder * 2) / 2)));
        if (sourceBorder <= 0) {
            return new PreparedTexture(sourceTexture, sourceSize, sourceGuide);
        }

        GeneratedTextureKey key = new GeneratedTextureKey(
                sourceTexture, sourceSize, sourceBorder, sourceGuide, targetWidth, targetHeight);
        PreparedTexture cached = GENERATED_TEXTURES.get(key);
        if (cached != null) {
            return cached;
        }

        if (targetWidth <= 0 || targetHeight <= 0) {
            return new PreparedTexture(sourceTexture, sourceSize, requestedGuide);
        }

        NativeImage preparedImage = null;
        try {
            var resource = Minecraft.getInstance().getResourceManager().getResource(sourceTexture);
            if (resource.isEmpty()) {
                return new PreparedTexture(sourceTexture, sourceSize, requestedGuide);
            }

            try (InputStream inputStream = resource.get().open(); NativeImage sourceImage = NativeImage.read(inputStream)) {
                // Rasterize the complete nine-slice at its final size. A single continuous texture
                // removes both guide pixels and UV seams between independently blitted patches.
                preparedImage = new NativeImage(sourceImage.format(), targetWidth, targetHeight, false);
                for (int y = 0; y < targetHeight; y++) {
                    int sourceY = mapNineSliceCoordinate(
                            y, targetHeight, sourceSize.height, sourceBorder, sourceGuide);
                    for (int x = 0; x < targetWidth; x++) {
                        int sourceX = mapNineSliceCoordinate(
                                x, targetWidth, sourceSize.width, sourceBorder, sourceGuide);
                        preparedImage.setPixelRGBA(x, y, sourceImage.getPixelRGBA(sourceX, sourceY));
                    }
                }
            }

            ResourceLocation generatedId = new ResourceLocation(
                    "bubble_anyway", "generated/9slice/" + generatedTextureSequence++);
            DynamicTexture dynamicTexture = new DynamicTexture(preparedImage);
            preparedImage = null;
            Minecraft.getInstance().getTextureManager().register(generatedId, dynamicTexture);
            PreparedTexture prepared = new PreparedTexture(
                    generatedId, new TextureSize(targetWidth, targetHeight), 0);
            GENERATED_TEXTURES.put(key, prepared);
            return prepared;
        } catch (IOException | RuntimeException ignored) {
            if (preparedImage != null) {
                preparedImage.close();
            }
            return new PreparedTexture(sourceTexture, sourceSize, requestedGuide);
        }
    }

    /** Draws ordinary or nine-slice textures through the same path for bubbles and controls. */
    private static boolean drawTexture(
            GuiGraphics graphics,
            ResourceLocation sourceTexture,
            int border,
            int guide,
            int x,
            int y,
            int width,
            int height,
            float alpha) {
        if (sourceTexture == null) {
            return false;
        }
        TextureSize sourceSize = textureSize(sourceTexture);
        if (sourceSize == null) {
            return false;
        }

        PreparedTexture prepared = border > 0
                ? prepareNineSliceTexture(sourceTexture, sourceSize, border, guide, width, height)
                : new PreparedTexture(sourceTexture, sourceSize, 0);
        ResourceLocation texture = prepared.texture();
        TextureSize preparedSize = prepared.size();
        Minecraft.getInstance().getTextureManager().getTexture(texture).setFilter(false, false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
        graphics.blit(texture, x, y, 0, 0.0F, 0.0F,
                width, height, preparedSize.width, preparedSize.height);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        return true;
    }

    private static int mapNineSliceCoordinate(
            int destinationCoordinate,
            int destinationSize,
            int sourceSize,
            int sourceBorder,
            int sourceGuide) {
        int destinationBorder = Math.min(sourceBorder, destinationSize / 2);
        int destinationCenterSize = destinationSize - destinationBorder * 2;
        int sourceCenterStart = sourceBorder + sourceGuide;
        int sourceCenterSize = sourceSize - sourceBorder * 2 - sourceGuide * 2;
        int sourceRightStart = sourceSize - sourceBorder;

        if (destinationCoordinate < destinationBorder) {
            return destinationCoordinate;
        }
        if (destinationCoordinate >= destinationSize - destinationBorder) {
            return sourceRightStart + destinationCoordinate - (destinationSize - destinationBorder);
        }
        if (destinationCenterSize <= 0 || sourceCenterSize <= 0) {
            return Math.min(sourceSize - 1, sourceCenterStart);
        }

        int centerOffset = destinationCoordinate - destinationBorder;
        return sourceCenterStart + Math.min(
                sourceCenterSize - 1,
                (int) ((long) centerOffset * sourceCenterSize / destinationCenterSize));
    }

    private static TextureSize textureSize(ResourceLocation texture) {
        if (TEXTURE_SIZES.containsKey(texture)) {
            return TEXTURE_SIZES.get(texture);
        }

        TextureSize size = null;
        try {
            var resource = Minecraft.getInstance().getResourceManager().getResource(texture);
            if (resource.isPresent()) {
                try (InputStream inputStream = resource.get().open(); NativeImage image = NativeImage.read(inputStream)) {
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
        int nbtStart = rawIcon.indexOf('{');
        ResourceLocation id = ResourceLocation.tryParse(
                nbtStart >= 0 ? rawIcon.substring(0, nbtStart).trim() : rawIcon);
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

    /**
     * Turns an icon string such as "minecraft:diamond" or "namespace:item{Snbt:1}" back into a stack.
     * The SNBT suffix comes from the toast conversion, which keeps the tag of the stack the source
     * mod drew, so NBT-specific models keep working here.
     */
    private static ItemStack parseIconStack(String rawIcon) {
        int nbtStart = rawIcon.indexOf('{');
        ResourceLocation id = ResourceLocation.tryParse(
                nbtStart >= 0 ? rawIcon.substring(0, nbtStart).trim() : rawIcon);
        if (id == null) {
            return ItemStack.EMPTY;
        }

        ItemStack stack = BuiltInRegistries.ITEM.getOptional(id).map(ItemStack::new).orElse(ItemStack.EMPTY);
        if (stack.isEmpty() || nbtStart < 0) {
            return stack;
        }
        try {
            stack.setTag(TagParser.parseTag(rawIcon.substring(nbtStart)));
        } catch (CommandSyntaxException | RuntimeException ignored) {
            // Malformed NBT keeps the plain item instead of dropping the icon entirely.
        }
        return stack;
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
        private final Prepared prepared;
        private long closingAt = NOT_CLOSING;

        private ActiveBubble(BubbleSpec spec, long createdAt, long sequence, boolean serverSourced, Prepared prepared) {
            this.prepared = prepared;
            this.spec = spec;
            this.createdAt = createdAt;
            this.sequence = sequence;
            this.serverSourced = serverSourced;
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

    // Live entries own their geometry. Replaced, removed or disconnected entries cannot leak into a global cache.
    private static final class Prepared {
        long epoch=Long.MIN_VALUE; Font font; BubbleLayout layout; ResolvedIcon icon;
        SightplaneSkin.Adapter skin; Object bounds;
    }
    private record QueuedBubble(BubbleSpec spec, long sequence, boolean serverSourced, Prepared prepared) {
    }

    private record RenderBubble(
            ActiveBubble active,
            BubbleLayout layout,
            ResolvedIcon icon,
            int stackOffset,
            float targetX,
            float targetY) {
    }

    private record TextureSize(int width, int height) {
    }

    private record ResolvedIcon(
            BubbleSpec.IconType type,
            ItemStack itemStack,
            ResourceLocation texture,
            TextureSize textureSize) {
        private static final ResolvedIcon EMPTY =
                new ResolvedIcon(BubbleSpec.IconType.NONE, ItemStack.EMPTY, null, null);

        private boolean isEmpty() {
            return type == BubbleSpec.IconType.NONE;
        }
    }

    private record GeneratedTextureKey(
            ResourceLocation sourceTexture,
            TextureSize sourceSize,
            int border,
            int guide,
            int targetWidth,
            int targetHeight) {
    }

    private record PreparedTexture(ResourceLocation texture, TextureSize size, int guide) {
    }

    private static final class BubbleLayout {
        private final int padding;
        private final float scale;
        private final SightplaneSkin.Adapter skin;
        private final List<TextLine> lines;
        private final int width;
        private final int height;
        private final int scaledWidth;
        private final int scaledHeight;
        private final int iconSize;
        private final int bodyHeight;
        private final int textStartX;
        private final int textAreaWidth;
        private final List<ControlPlacement> controls;

        private BubbleLayout(
                List<TextLine> lines,
                int width,
                int height,
                float scale,
                int iconSize,
                int bodyHeight,
                int textStartX,
                int textAreaWidth,
                List<ControlPlacement> controls, int padding, float fontScale, SightplaneSkin.Adapter skin) {
            this.padding=padding; this.scale=fontScale; this.skin=skin;
            this.lines = lines;
            this.width = width;
            this.height = height;
            this.scaledWidth = Math.round(width * scale);
            this.scaledHeight = Math.round(height * scale);
            this.iconSize = iconSize;
            this.bodyHeight = bodyHeight;
            this.textStartX = textStartX;
            this.textAreaWidth = textAreaWidth;
            this.controls = List.copyOf(controls);
        }

        private static BubbleLayout create(Font font, BubbleSpec spec, int screenWidth, boolean hasIcon, float fontScale, SightplaneSkin.Adapter skin) {
            // Standard appearances follow the library's physical-pixel grid; explicit author
            // values remain in bubble-local units, the same space used for pointer hit tests.
            double pxPerLocal = Math.max(.001, outputScale * spec.scale());
            int padding = skin!=null && spec.padding()==BubbleSpec.DEFAULT_PADDING ?
                    Math.max(1,(int)Math.round(insetPx/pxPerLocal)) : spec.padding();
            int gap = skin!=null && spec.controls().gap()==4 ?
                    Math.max(1,(int)Math.round(gapPx/pxPerLocal)) : spec.controls().gap();
            int maxWidth = Math.min(spec.maxWidth(), Math.max(1,(int)Math.floor((screenWidth - SCREEN_MARGIN*2)/spec.scale())));
            int iconWidth = hasIcon ? spec.iconSize() + spec.iconGap() : 0;
            int contentWidth = spec.width() > 0
                    ? Math.max(1, spec.width() - padding * 2 - iconWidth)
                    : Math.max(1, maxWidth - padding * 2 - iconWidth);
            List<TextLine> lines = layoutText(font, spec, contentWidth,fontScale,skin);
            int measuredWidth = lines.stream().mapToInt(TextLine::width).max().orElse(0);
            int controlsWidth = controlsWidth(font, spec, maxWidth,fontScale,gap,skin != null);
            int width = spec.width() > 0
                    ? spec.width()
                    : Math.max(autoWidth(measuredWidth, padding, iconWidth, maxWidth, spec.scale()),
                    Math.min(maxWidth, controlsWidth + padding * 2));
            int bodyHeight = Math.max(Math.max(9, lines.stream().mapToInt(TextLine::height).sum()), hasIcon ? spec.iconSize() : 0);
            List<ControlPlacement> controls = layoutControls(font, spec, width, bodyHeight,fontScale,skin,padding,gap);
            int controlsHeight = controls.isEmpty() ? 0
                    : controls.stream().mapToInt(control -> control.y + control.height).max().orElse(0)
                    - (padding + bodyHeight);
            int minimumHeight = padding * 2 + bodyHeight + controlsHeight;
            int height = spec.height() > 0 ? Math.max(spec.height(), minimumHeight) : minimumHeight;
            int textStartX = padding + iconWidth;
            int textAreaWidth = Math.max(1, width - padding - textStartX);
            return new BubbleLayout(lines, width, height, spec.scale(), hasIcon ? spec.iconSize() : 0,
                    bodyHeight, textStartX, textAreaWidth, controls,padding,fontScale,skin);
        }

        private static int controlsWidth(Font font, BubbleSpec spec, int maxWidth,float fontScale,int gap,boolean themed) {
            if (spec.controls().isEmpty()) return 0;
            int width = 0;
            if (spec.controls().layout() == BubbleControls.Layout.VERTICAL) {
                for (BubbleControl control : spec.controls().items()) {
                    width = Math.max(width, controlWidth(font, spec.controls(), control,fontScale,themed));
                }
                return width;
            }
            for (int index = 0; index < spec.controls().items().size(); index++) {
                if (index > 0) width += gap;
                width += controlWidth(font, spec.controls(), spec.controls().items().get(index),fontScale,themed);
            }
            return Math.min(maxWidth, width);
        }

        private static List<ControlPlacement> layoutControls(Font font, BubbleSpec spec, int width, int bodyHeight,float fontScale,SightplaneSkin.Adapter skin,int padding,int gap) {
            if(spec.controls().isEmpty())return List.of();
            int inset=BubbleControlRows.inset(width,padding);
            int available=Math.max(1,width-inset*2);
            boolean vertical=spec.controls().layout()==BubbleControls.Layout.VERTICAL;
            int capacity=BubbleControlRows.capacity(available,gap,vertical);
            var items=spec.controls().items();
            var result=new ArrayList<ControlPlacement>(items.size());
            int y=padding+bodyHeight+gap;
            for(int start=0;start<items.size();start+=capacity){
                int size=Math.min(capacity,items.size()-start),rowHeight=0;
                for(int index=0;index<size;index++){
                    BubbleControl control=items.get(start+index);
                    rowHeight=Math.max(rowHeight,controlHeight(spec.controls(),control,fontScale));
                }
                int x=inset;
                for(int index=0;index<size;index++){
                    BubbleControl control=items.get(start+index);
                    int w=BubbleControlRows.width(available,gap,size,index);
                    result.add(new ControlPlacement(control,x,y,w,rowHeight,skin==null?null:skin.bounds(x,y,w,rowHeight),labels(font,spec.controls(),control,w,fontScale,skin)));
                    x+=w+gap;
                }
                y+=rowHeight+gap;
            }
            return result;
        }

        private static int controlWidth(Font font, BubbleControls controls, BubbleControl control,float fontScale,boolean themed) {
            BubbleControlStyle.State state = controls.style(control.style()).normal();
            int textWidth = Math.round(font.width(controlComponent(control.text(), state,themed)) * (state.scale()*fontScale));
            int automatic = Math.max(40, textWidth + state.padding() * 2);
            return control.width() > 0 ? control.width() : automatic;
        }

        private static int controlHeight(BubbleControls controls, BubbleControl control,float fontScale) {
            int h=BubbleControl.DEFAULT_HEIGHT;
            BubbleControlStyle style=controls.style(control.style());
            for(var mode:BubbleControlStyle.InteractionState.values()){
                var value=style.state(mode);
                h=Math.max(h,Math.round(9f*value.scale()*fontScale)+value.padding()*2+1);
            }
            return Math.max(h,control.height());
        }

        private static List<TextLine> layoutText(Font font, BubbleSpec spec, int contentWidth,float fontScale,SightplaneSkin.Adapter skin) {
            int nativeHeight = font.lineHeight;
            var wrapped = BubbleTextFlow.wrap(spec.textParts(), BubbleSpec.TextPart::text, (part, text) ->
                    (int)Math.ceil(font.width(component(part, text, skin)) * (part.scale()*fontScale)), contentWidth);
            var lines = new ArrayList<TextLine>(wrapped.size());
            for (int i=0; i<wrapped.size(); i++) {
                var line = new TextLine();
                line.height = BubbleTextFlow.inkHeight(nativeHeight, fontScale, false);
                float largestScale = fontScale;
                for (var piece : wrapped.get(i)) {
                    var part = piece.part();
                    var value = component(part, piece.text(), skin);
                    float scale = part.scale()*fontScale;
                    int nativeWidth = font.width(value);
                    // Only an indivisible glyph wider than the entire column can reach this limit.
                    if (nativeWidth*scale > contentWidth) scale = contentWidth/(float)nativeWidth;
                    int advance = (int)Math.ceil(nativeWidth*scale);
                    boolean shadow = BubbleTextFlow.drawShadow(skin != null, part.shadow());
                    line.runs.add(new TextRun(part, value, scale, advance, shadow));
                    line.width += advance;
                    line.height = Math.max(line.height, BubbleTextFlow.inkHeight(nativeHeight, scale,
                            shadow || part.underlined()));
                    largestScale = Math.max(largestScale, scale);
                }
                if (i+1 < wrapped.size()) line.height += BubbleTextFlow.gap(cachedLineGap, spec.lineSpacing(), largestScale);
                lines.add(line);
            }
            return lines;
        }

        private static Component component(BubbleSpec.TextPart part, String text,SightplaneSkin.Adapter skin) {
            Style style = Style.EMPTY.withColor(TextColor.fromRgb((skin==null?part.color():skin.ink(part.color())) & 0x00FFFFFF))
                    .withBold(BubbleTextFlow.drawBold(skin != null, part.bold()))
                    .withItalic(part.italic())
                    .withUnderlined(part.underlined())
                    .withStrikethrough(part.strikethrough())
                    .withObfuscated(part.obfuscated());
            return Component.literal(text).withStyle(style);
        }

        private static int autoWidth(int measuredWidth, int padding, int iconWidth, int maxWidth, float scale) {
            int contentWidth = measuredWidth + padding * 2 + iconWidth;
            int logicalWidth = Math.max(80, contentWidth);
            int requiredDisplayWidth = (int) Math.ceil(contentWidth * scale);

            // Keep the scaled background at least as wide as the measured content.
            // This avoids losing the last screen pixel when scale is fractional.
            while (logicalWidth < maxWidth && Math.round(logicalWidth * scale) < requiredDisplayWidth) {
                logicalWidth++;
            }
            return Math.min(maxWidth, logicalWidth);
        }
    }

    private static final class TextLine {
        private final List<TextRun> runs = new ArrayList<>();
        private int width, height; // complete measured line step incl. interline gap; final line has no gap
        private List<TextRun> runs() { return runs; }
        private int width() { return width; }
        private int height() { return height; }
    }
    private record TextRun(BubbleSpec.TextPart part, Component component, float scale, int advance, boolean shadow) {}

    private record ControlSize(BubbleControl control, int width, int height) {
    }


    private record ControlLabel(Component component,int width,int height,float scale,int cap,int limit,int sharedWidth,boolean shadow) {}
    private static ControlLabel[] labels(Font font,BubbleControls controls,BubbleControl control,int width,float fontScale,SightplaneSkin.Adapter skin) {
        var modes=BubbleControlStyle.InteractionState.values();
        var labels=new ControlLabel[modes.length];
        var style=controls.style(control.style());
        String text=control.text()==null?"":control.text();
        int count=text.codePointCount(0,text.length());
        for(var mode:modes){
            var state=style.state(mode);
            float scale=state.scale()*fontScale;
            boolean theme = skin != null && themeControl(state);
            int cap=Math.max(1,Math.round(font.lineHeight*scale));
            boolean shadow = BubbleTextFlow.drawShadow(skin != null, state.shadow());
            int limit=Math.max(0,width-2*state.padding()-(shadow?1:0));
            Component label=controlComponent(text,state,skin != null);
            if(Math.ceil(font.width(label)*scale)>limit){
                Component dots=controlComponent("…",state,skin != null);
                if(Math.ceil(font.width(dots)*scale)>limit)label=controlComponent("",state,skin != null);
                else{
                    int low=0,high=count;
                    while(low<high){
                        int mid=(low+high+1)/2;
                        String v=text.substring(0,text.offsetByCodePoints(0,mid))+"…";
                        if(Math.ceil(font.width(controlComponent(v,state,skin != null))*scale)<=limit)low=mid;
                        else high=mid-1;
                    }
                    label=controlComponent(text.substring(0,text.offsetByCodePoints(0,low))+"…",state,skin != null);
                }
            }
            labels[mode.ordinal()]=new ControlLabel(label,Math.round(font.width(label)*scale),
                    Math.max(9,Math.round(9f*scale)),scale,cap,limit,theme?skin.labelWidth(label,cap,limit):-1,shadow);
        }
        return labels;
    }

    private record ControlPlacement(BubbleControl control, int x, int y, int width, int height,Object bounds,ControlLabel[] labels) {
        private boolean contains(double localX, double localY) {
            return localX >= x && localX < x + width && localY >= y && localY < y + height;
        }
    }
}
