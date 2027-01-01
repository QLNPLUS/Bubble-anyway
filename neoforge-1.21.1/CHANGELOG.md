## 1.8.3

- Keep the whole 3D item inside its notification depth layer on Sightplane surfaces; render complete blocks and thin models while preserving native item size, lighting, and the original standalone bubble style.

## 1.8.2

- Use regular-weight glyphs for recipe titles, rich text and controls on Sightplane surfaces. Native bubble themes keep their authored bold and shadow, and colors are unchanged.

## 1.8.0

- Opt-in mod gameplay messages can use client-localized, non-interactive notification bubbles. Ordinary chat and unsupported messages remain native.
- Wrap localized and styled text using the actual font and width. Preserve explicit/blank lines; client line gap defaults to 3 (0–12).
- Standard Sightplane buttons use the shared label renderer and no drop shadow; standalone and custom button styling remains intact.
- Sightplane Config Mod now exposes native client toast, theme, text spacing and diagnostic options alongside appearance settings.

## 1.7.0

- Notification action rows fill their available inner width with equal peers and consistent gaps; narrow rows wrap and long labels are shortened within their actual hit boxes.
- Reuse prepared notification text, icons, placement and priority admission until content, viewport, font or resource packs change.
- Optional Sightplane UI Library Gaussian surfaces, shared controls, fonts, spacing, and Config Mod registration. Standalone and authored theme behavior remains available.

## 1.6.0

- Recipe unlock bubbles now use the unlocked item's icon instead of the crafting station.
- FTB Quests bubbles preserve item components used by quest icons and choose the first usable frame from animated icons.
- Hidden completion notifications suppress both the bubble and the original toast, including when the setting is inherited from a quest's parent.
- Server-sent item icons can carry full item data without being truncated.

## 1.5.0

- Added clickable bubble controls with multiple buttons, layouts, hover/pressed states, and textured nine-slice button backgrounds.
- Added Java and KubeJS click events exposing the player, bubble ID, control ID, and custom control data.
- Added Builder APIs for bubbles and controls, compact control JSON, and theme-based control definitions and overrides.
- Controls only capture mouse input while a GUI screen owns the cursor; normal game camera movement is unaffected.
- Themes are requested on demand instead of fully synchronized at login.

## 1.4.0

- Added permanent bubbles with `duration: -1` and same-ID removal requests that play the original exit animation.
- Added configurable `lineSpacing` for multi-line bubble text and automatic height calculation.
- Synchronized the new JSON and network payload fields across the supported loaders.

## 1.3.0

- Fixed recipe unlock Toasts so their title and description use the selected Minecraft language.
- Updated all supported loader builds to version 1.3.0.

## 1.2.0

- Synchronized pause-screen render layers across the multi-loader builds.
- Added explicit below-pause and above-pause rendering for ordinary bubbles and converted Toasts.
- Updated network payload compatibility and built-in theme defaults.
- Expanded diagnostics for theme loading, Toast interception, icon conversion, and pause behavior.

## 1.1.0

- Added optional diagnostics and automated startup/world smoke-test support.
- Fixed rapid multi-bubble admission and layered rendering behavior.
- Moved HUD rendering after the vanilla saving-indicator layer to stay above chat and hotbar content.
- Added advancement, recipe, and FTB Quests toast conversion support.

## 1.0.2

- Fixed textured bubble backgrounds so PNG and nine-slice materials fade in and out with the text.

## 1.0.1

- Fixed the built-in theme IDs to `bubble_anyway:default` and `bubble_anyway:modern`.

## 1.0.0

- Added NeoForge 1.21.1 support with a high-priority GUI layer.
- Added command, Java server API, server KubeJS API, and client KubeJS API triggers.
- Added anchors, outside-to-inside slide animations, fade-in/fade-out, priorities, replacement, and clearing.
- Added automatic sizing, wrapping, text alignment, formatting, item icons, sounds, and nine-slice PNG backgrounds with guide pixels.
- Added independent X/Y offsets for icons and text, plus `textColor` JSON override support.
- Added client showcase and server-event examples.
- Bundled `background.png`, `background_modern.png`, and default theme presets.
