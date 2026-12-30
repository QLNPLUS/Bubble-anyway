package com.bubbleanyway.config;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

/** Client-side switches for replacing vanilla and supported third-party toasts. */
public final class BubbleClientConfig {
    private static final String CONFIG_FILE = "bubble_anyway/client.toml";
    public static final ForgeConfigSpec SPEC;

    private static final ForgeConfigSpec.BooleanValue SIGHTPLANE_UI;
    private static final ForgeConfigSpec.IntValue LINE_GAP;
    private static final ForgeConfigSpec.BooleanValue BUSINESS_NOTICES;
    private static final ForgeConfigSpec.BooleanValue ENABLED;
    private static final ForgeConfigSpec.ConfigValue<String> FALLBACK;
    private static final ForgeConfigSpec.BooleanValue ADVANCEMENT_ENABLED;
    private static final ForgeConfigSpec.ConfigValue<String> ADVANCEMENT_TASK_THEME;
    private static final ForgeConfigSpec.ConfigValue<String> ADVANCEMENT_GOAL_THEME;
    private static final ForgeConfigSpec.ConfigValue<String> ADVANCEMENT_CHALLENGE_THEME;
    private static final ForgeConfigSpec.BooleanValue RECIPE_ENABLED;
    private static final ForgeConfigSpec.ConfigValue<String> RECIPE_THEME;
    private static final ForgeConfigSpec.BooleanValue FTB_QUESTS_ENABLED;
    private static final ForgeConfigSpec.ConfigValue<String> FTB_COMPLETION_THEME;
    private static final ForgeConfigSpec.ConfigValue<String> FTB_REWARD_THEME;
    private static final ForgeConfigSpec.BooleanValue DIAGNOSTICS_ENABLED;
    private static final ForgeConfigSpec.BooleanValue DIAGNOSTIC_TEST_BUBBLE;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.comment("Bubble Anyway client toast integration settings.",
                "Themes are defined in config/bubble_anyway/themes.json or resource/data packs.").push("toast");
        ENABLED = builder.comment("Enable toast conversion in general.").define("enabled", true);
        FALLBACK = builder.comment("Behavior for supported toast types whose conversion fails: ORIGINAL or IGNORE.")
                .define("fallback", "ORIGINAL");

        builder.push("advancement");
        ADVANCEMENT_ENABLED = builder.comment("Replace advancement toasts with Bubble Anyway bubbles.")
                .define("enabled", true);
        ADVANCEMENT_TASK_THEME = builder.define("taskTheme", "bubble_anyway:toast_advancement_task");
        ADVANCEMENT_GOAL_THEME = builder.define("goalTheme", "bubble_anyway:toast_advancement_goal");
        ADVANCEMENT_CHALLENGE_THEME = builder.define("challengeTheme", "bubble_anyway:toast_advancement_challenge");
        builder.pop();

        builder.push("recipe");
        RECIPE_ENABLED = builder.comment("Replace recipe unlock toasts with Bubble Anyway bubbles.")
                .define("enabled", true);
        RECIPE_THEME = builder.define("theme", "bubble_anyway:toast_recipe");
        builder.pop();

        builder.push("ftbQuests");
        FTB_QUESTS_ENABLED = builder.comment("Replace supported FTB Quests completion and reward toasts.")
                .define("enabled", true);
        FTB_COMPLETION_THEME = builder.define("completionTheme", "bubble_anyway:toast_ftb_completion");
        FTB_REWARD_THEME = builder.define("rewardTheme", "bubble_anyway:toast_ftb_reward");
        builder.pop();
        builder.pop();

        builder.push("appearance");
        SIGHTPLANE_UI = builder.comment("Use Sightplane UI Library for standard notification panels and controls when installed.",
                "Disable to restore the original skin; custom-background themes keep their artwork.")
                .define("sightplaneUi", true);
        builder.pop();
        builder.push("text");
        LINE_GAP = builder.comment("Extra logical pixels between adjacent wrapped or explicit text lines.")
                .defineInRange("lineGap", 3, 0, 12);
        builder.pop();
        builder.push("notices");
        BUSINESS_NOTICES = builder.comment("Present explicitly marked gameplay feedback as bubbles. Disable for native messages.")
                .define("enabled", true);
        builder.pop();
        builder.push("debug");
        DIAGNOSTICS_ENABLED = builder.comment("Log one automatic client diagnostics report after joining a world.")
                .define("diagnosticsEnabled", false);
        DIAGNOSTIC_TEST_BUBBLE = builder.comment("Show one visual diagnostics bubble after the report.")
                .define("showTestBubble", false);
        builder.pop();
        SPEC = builder.build();
    }

    private BubbleClientConfig() {
    }

    public static void register() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, SPEC, CONFIG_FILE);
    }

    public static boolean sightplaneUi() { return SIGHTPLANE_UI.get(); }

    public static void setSightplaneUi(boolean enabled) {
        SIGHTPLANE_UI.set(enabled);
        SPEC.save();
    }

    public static int lineGap() { return NativeBubbleConfigEditor.get("text.lineGap", LINE_GAP); }

    public static boolean businessNotices() { return BUSINESS_NOTICES.get(); }

    public static boolean enabled() {
        return NativeBubbleConfigEditor.get("toast.enabled", ENABLED);
    }

    public static boolean advancementEnabled() {
        return enabled() && NativeBubbleConfigEditor.get("toast.advancement.enabled", ADVANCEMENT_ENABLED);
    }

    public static boolean recipeEnabled() {
        return enabled() && NativeBubbleConfigEditor.get("toast.recipe.enabled", RECIPE_ENABLED);
    }

    public static boolean ftbQuestsEnabled() {
        return enabled() && NativeBubbleConfigEditor.get("toast.ftbQuests.enabled", FTB_QUESTS_ENABLED);
    }

    public static String fallback() {
        String value = NativeBubbleConfigEditor.get("toast.fallback", FALLBACK);
        return "IGNORE".equalsIgnoreCase(value) ? "IGNORE" : "ORIGINAL";
    }

    public static String advancementTheme(String frame) {
        return switch (frame.toUpperCase()) {
            case "GOAL" -> NativeBubbleConfigEditor.get("toast.advancement.goalTheme", ADVANCEMENT_GOAL_THEME);
            case "CHALLENGE" -> NativeBubbleConfigEditor.get("toast.advancement.challengeTheme", ADVANCEMENT_CHALLENGE_THEME);
            default -> NativeBubbleConfigEditor.get("toast.advancement.taskTheme", ADVANCEMENT_TASK_THEME);
        };
    }

    public static String recipeTheme() {
        return NativeBubbleConfigEditor.get("toast.recipe.theme", RECIPE_THEME);
    }

    public static String ftbCompletionTheme() {
        return NativeBubbleConfigEditor.get("toast.ftbQuests.completionTheme", FTB_COMPLETION_THEME);
    }

    public static String ftbRewardTheme() {
        return NativeBubbleConfigEditor.get("toast.ftbQuests.rewardTheme", FTB_REWARD_THEME);
    }

    public static boolean diagnosticsEnabled() {
        return NativeBubbleConfigEditor.get("debug.diagnosticsEnabled", DIAGNOSTICS_ENABLED);
    }

    public static boolean showDiagnosticBubble() {
        return diagnosticsEnabled() && NativeBubbleConfigEditor.get("debug.showTestBubble", DIAGNOSTIC_TEST_BUBBLE);
    }
}
