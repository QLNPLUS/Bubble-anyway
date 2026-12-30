package com.bubbleanyway.config;

import com.electronwill.nightconfig.toml.TomlParser;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Optional editor for Bubble's existing, loader-owned client.toml. The editor
 * surgically patches its actual bytes, never a mirror; the normal loader
 * watcher still sees changes; the accepted snapshot also works without it. Separate registry owners
 * keep the native and glass TOML transactions independent and atomic.
 */
public final class NativeBubbleConfigEditor {
    private static final String PREFIX = "dev.sightplane.ui.config.";
    private static volatile Map<String, Object> current = Map.of();
    private static MethodHandle snapshot;

    /** One last-known-good snapshot of the actual native file. This also makes
     * Apply live when the launcher disables its normal config-file watcher. */
    @SuppressWarnings("unchecked")
    static <T> T get(String key, Supplier<T> nativeValue) {
        Object edited = current.get(key);
        return edited == null ? nativeValue.get() : (T) edited;
    }
    private enum Type { FLAG, MODE, GAP, THEME }
    private record Field(String path, Type type, Object reset) {}
    private static final List<Field> FIELDS = List.of(
        new Field("text.lineGap", Type.GAP, 3),
        new Field("toast.enabled", Type.FLAG, true),
        new Field("toast.fallback", Type.MODE, "ORIGINAL"),
        new Field("toast.advancement.enabled", Type.FLAG, true),
        new Field("toast.advancement.taskTheme", Type.THEME, "bubble_anyway:toast_advancement_task"),
        new Field("toast.advancement.goalTheme", Type.THEME, "bubble_anyway:toast_advancement_goal"),
        new Field("toast.advancement.challengeTheme", Type.THEME, "bubble_anyway:toast_advancement_challenge"),
        new Field("toast.recipe.enabled", Type.FLAG, true),
        new Field("toast.recipe.theme", Type.THEME, "bubble_anyway:toast_recipe"),
        new Field("toast.ftbQuests.enabled", Type.FLAG, true),
        new Field("toast.ftbQuests.completionTheme", Type.THEME, "bubble_anyway:toast_ftb_completion"),
        new Field("toast.ftbQuests.rewardTheme", Type.THEME, "bubble_anyway:toast_ftb_reward"),
        new Field("debug.diagnosticsEnabled", Type.FLAG, false),
        new Field("debug.showTestBubble", Type.FLAG, false)
    );
    private static MethodHandle poll;
    private static Object store;

    public static void register() {
        registerAt(net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get().resolve("bubble_anyway/client.toml"));
    }

    static void registerAt(Path path) {
        if (store != null) return;
        try {
            Object next = create(path);
            String api = PREFIX;
            Class<?> entry = Class.forName(api + "UiConfigRegistry$Entry");
            var owner = entry.getConstructor(String.class, String.class, Supplier.class)
                .newInstance("bubble_anyway_client", "configui.owner.bubble_anyway_client", (Supplier<Object>) () -> next);
            var nextPoll = MethodHandles.publicLookup().unreflect(next.getClass().getMethod("poll"))
                .asType(MethodType.methodType(Object.class, Object.class));
            snapshot = MethodHandles.publicLookup().unreflect(next.getClass().getMethod("snapshot"))
                .asType(MethodType.methodType(Object.class, Object.class));
            Class.forName(api + "UiConfigRegistry").getMethod("register", entry).invoke(null, owner);
            poll = nextPoll;
            store = next;
        } catch (ReflectiveOperationException | LinkageError | IOException | RuntimeException ex) {
            LogUtils.getLogger().warn("Bubble client settings editor unavailable; ordinary client.toml remains active", ex);
        }
    }

    @SuppressWarnings("unchecked")
    public static void tick() {
        if (store == null) return;
        try {
            Object ignored = (Object) poll.invokeExact(store);
            current = (Map<String, Object>) (Object) snapshot.invokeExact(store);
        } catch (VirtualMachineError | ThreadDeath fatal) { throw fatal; }
        catch (Throwable ignored) { /* Keep the last valid native snapshot. */ }
    }

    static Object create(Path path) throws ReflectiveOperationException, IOException {
        String api = PREFIX;
        var schemaType = Class.forName(api + "UiConfigSchema");
        var value = Class.forName(api + "UiConfigSchema$Value");
        var key = schemaType.getMethod("key", String.class, value, Function.class, Object.class);
        var codecs = new EnumMap<Type, Object>(Type.class);
        codecs.put(Type.FLAG, schemaType.getMethod("bool").invoke(null));
        codecs.put(Type.GAP, schemaType.getMethod("integer", int.class, int.class).invoke(null, 0, 12));
        codecs.put(Type.MODE, schemaType.getMethod("choice", String[].class).invoke(null, (Object) new String[]{"ORIGINAL", "IGNORE"}));
        codecs.put(Type.THEME, value.getConstructor(String.class, List.class, Function.class, Function.class, Function.class)
            .newInstance("namespace:path", List.of(), (Function<String, String>) NativeBubbleConfigEditor::theme,
                (Function<String, String>) s -> "\"" + theme(s) + "\"", Function.identity()));
        List<Object> fields = new ArrayList<>();
        for (var f : FIELDS) fields.add(key.invoke(null, f.path(), codecs.get(f.type()),
            (Function<Map<String, Object>, Object>) snapshot -> snapshot.get(f.path()), f.reset()));
        Object schema = schemaType.getConstructor(Collection.class).newInstance(fields);

        // Forge creates the native file. Never race initialization, replace it
        // with defaults, follow an unexpected link or read an unbounded file.
        if (!Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Native client config has not been initialized");
        String current;
        try (var in = Files.newInputStream(path)) {
            byte[] bytes = in.readNBytes(65537);
            if (bytes.length > 65536) throw new IOException("Native config exceeds the editor size limit");
            current = new String(bytes, StandardCharsets.UTF_8);
        }
        var config = Class.forName(api + "UiConfig");
        Object result = config.getConstructor(Path.class, String.class, Function.class, schemaType)
            .newInstance(path, current, (Function<String, Map<String, Object>>) NativeBubbleConfigEditor::decode, schema);
        config.getMethod("reload").invoke(result);
        return result;
    }

    private static Map<String,Object> decode(String text) {
        var toml = new TomlParser().parse(text.startsWith("\uFEFF") ? text.substring(1) : text);
        var out = new LinkedHashMap<String, Object>();
        for (var f : FIELDS) {
            Object v = toml.get(f.path());
            if (v == null) v = f.reset();
            switch (f.type()) {
                case FLAG -> { if (!(v instanceof Boolean)) throw new IllegalArgumentException(f.path() + ": true | false"); }
                case GAP -> {
                    if (!(v instanceof Integer n) || n < 0 || n > 12)
                        throw new IllegalArgumentException("text.lineGap: 0..12 (integer)");
                }
                case MODE -> {
                    if (!(v instanceof String s)) throw new IllegalArgumentException("toast.fallback: ORIGINAL | IGNORE");
                    v = s.equalsIgnoreCase("IGNORE") ? "IGNORE" : "ORIGINAL";
                }
                case THEME -> {
                    // Existing strings remain visible even when misspelled so
                    // the user can correct them. Newly entered values validate.
                    if (!(v instanceof String)) throw new IllegalArgumentException(f.path() + ": namespace:path");
                }
            }
            out.put(f.path(), v);
        }
        return Map.copyOf(out);
    }

    private static String theme(String raw) {
        String s = raw;
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1);
        if (s.length() > 256 || !s.matches("(?:[a-z0-9_.-]+:)?[a-z0-9_./-]+"))
            throw new IllegalArgumentException("Expected a Minecraft theme identifier (namespace:path)");
        return s;
    }
    private NativeBubbleConfigEditor() {}
}
