package com.bubbleanyway.api.client;

import com.bubbleanyway.client.BubbleOverlay;
import com.bubbleanyway.config.BubbleClientConfig;
import com.bubbleanyway.data.BubbleSpec;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.client.Minecraft;

/** Optional local/remote business notification presentation endpoint. This is client-only.
 * A false return leaves delivery (including interactive rich text) entirely to vanilla.
 * No code, commands or controls are accepted from a notice. See BUSINESS_NOTICES.md. */
public final class BusinessNotices {
    private static final String PREFIX = "bubbleanyway.notice.v1/";
    private static final long COPY_WINDOW = 15_000_000_000L;
    private static final int MAX_RECENT = 128, MAX_ACTIVE = 8, MAX_PARTS = 48, MAX_LENGTH = 512;
    private record Accepted(long at, boolean loggedChatCopy) {}
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("Bubble Anyway/Gameplay notices");
    private static final LinkedHashMap<String, Accepted> recent = new LinkedHashMap<>();
    private static WeakReference<Object> lastConnection = new WeakReference<>(null);
    private static final Object EMPTY_CONTENT = Component.empty().getContents();

    private BusinessNotices() {}

    /** Object parameter is a stable reflection signature across mappings. Must run on the game thread. */
    public static boolean tryAccept(Object component) {
        return tryAcceptSystem(component, true); // Local APIs do not imply a chat log entry.
    }

    /** Network adapter: keep a log entry only for a chat copy that vanilla would have logged. */
    public static boolean tryAcceptSystem(Object component, boolean overlay) {
        if (!(component instanceof Component envelope) || envelope.getSiblings().size() != 2) return false;
        return accept(envelope, !overlay);
    }

    private static boolean accept(Component envelope, boolean logChat) {
        try {
            var stamp = envelope.getSiblings().get(0);
            var raw = stamp.getStyle().getInsertion();
            if (raw == null || !raw.startsWith(PREFIX) || raw.length() > PREFIX.length() + 32 + 37
                    || !Style.EMPTY.equals(envelope.getStyle()) || !EMPTY_CONTENT.equals(envelope.getContents())
                    || !stamp.getSiblings().isEmpty() || !EMPTY_CONTENT.equals(stamp.getContents())
                    || !Style.EMPTY.withInsertion(raw).equals(stamp.getStyle())) return false;
            var game = Minecraft.getInstance();
            if (!game.isSameThread() || game.level == null || game.getConnection() == null
                    || game.options.hideGui || game.screen instanceof net.minecraft.client.gui.screens.ChatScreen
                    || !BubbleClientConfig.businessNotices()) return false;
            int slash = raw.indexOf('/', PREFIX.length());
            if (slash <= PREFIX.length() || slash > PREFIX.length() + 32 || raw.length() - slash != 37) return false;
            for (int i = PREFIX.length(); i < slash; i++) {
                char c = raw.charAt(i);
                if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '-' || c == '.')) return false;
            }
            String nonce = raw.substring(slash + 1);
            if (!UUID.fromString(nonce).toString().equals(nonce)) return false;

            var body = envelope.getSiblings().get(1);
            var parts = new ArrayList<BubbleSpec.TextPart>();
            var plain = new StringBuilder();
            // Resolve the original Component only here, with the receiving client's translations.
            boolean unsupported = body.visit((style, text) -> {
                if (text.isEmpty()) return Optional.<Boolean>empty();
                if (parts.size() >= MAX_PARTS || text.length() > MAX_LENGTH - plain.length()
                        || style.getClickEvent() != null || style.getHoverEvent() != null
                        || style.getInsertion() != null || style.isObfuscated()
                        || !Objects.equals(style.getFont(), Style.EMPTY.getFont()) || style.getShadowColor() != null)
                    return Optional.of(true);
                int color = style.getColor() == null ? BubbleSpec.DEFAULT_TEXT_COLOR : 0xFF000000 | style.getColor().getValue();
                parts.add(new BubbleSpec.TextPart(text, "", color, 1.0F, style.isBold(), style.isItalic(),
                        style.isUnderlined(), style.isStrikethrough(), false, true));
                plain.append(text);
                return Optional.empty();
            }, Style.EMPTY).orElse(false);
            if (unsupported || plain.toString().isBlank()) return false;

            Object connection = game.getConnection();
            if (lastConnection.get() != connection) {
                recent.clear();
                lastConnection = new WeakReference<>(connection);
            }
            long now = System.nanoTime();
            recent.entrySet().removeIf(entry -> now - entry.getValue().at() >= COPY_WINDOW);
            var prior = recent.get(raw);
            if (prior != null) {
                if (logChat && !prior.loggedChatCopy()) {
                    recent.put(raw, new Accepted(prior.at(), true));
                    logAcceptedChat(plain);
                }
                return true; // only a twin of an already accepted event
            }
            if (BubbleOverlay.activeCount() + BubbleOverlay.pendingCount() >= MAX_ACTIVE) return false;

            var spec = BubbleSpec.builder().id(raw).text(plain.toString()).textParts(parts)
                    .anchor(BubbleSpec.Anchor.TOP_RIGHT).replace(false).build();
            if (!BubbleOverlay.enqueueBusiness(spec)) return false;
            if (recent.size() >= MAX_RECENT) recent.remove(recent.keySet().iterator().next());
            recent.put(raw, new Accepted(now, logChat));
            if (logChat) logAcceptedChat(plain);
            return true;
        } catch (RuntimeException | LinkageError unavailable) {
            // Unrecognised encoding / bad configuration / optional renderer: NEVER cancel original.
            return false;
        }
    }
    private static void logAcceptedChat(StringBuilder text) {
        // Retain ordinary client-log traceability, never log actionbar-only notices.
        // Logging is not delivery: a failed logger must not duplicate an already admitted bubble.
        try { LOG.info("[CHAT] {}", text.toString().replace("\r", "\\r").replace("\n", "\\n")); }
        catch (RuntimeException ignored) { }
    }

}
