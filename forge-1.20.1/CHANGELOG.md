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
- Use the UI Library Gaussian scene renderer for standard notifications (one cropped batch, ordered shared capture during fades or overlaps). Configure notification appearance through the Sightplane Config Mod, including tint, opacity, Gaussian enable and strength.
- Optional Sightplane UI Library notification surfaces, controls and adjustable typography. Custom artwork and original standalone rendering remain available.
- Reuse measured text, geometry and queue admission until the content or viewport changes. Rebuild these on resource reload, with no change to priority, click routing, animations or network format.

## 1.6.0

- Recipe unlock bubbles now show the item the unlock lets you craft instead of the crafting station.
- FTB Quests bubbles keep the full item data of the icon FTB Quests provides, so quest icons that share one item ID and differ only by NBT (guns, for example) render with the correct texture, and animated quest icons use their first frame instead of showing nothing.
- FTB Quests bubbles now respect hidden notifications: when a quest, its chapter, or the quest file disables completion toasts, both the bubble and the original toast stay hidden. Reward claim toasts still follow FTB Quests' own reward settings.
- Server-sent bubbles can carry item icons with NBT without being truncated.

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

- Added configurable pause-screen render layers. Ordinary bubbles stay below the pause screen; converted Toast bubbles stay above it.
- Added optional diagnostics and automated startup/world smoke-test support.
- Fixed rapid multi-bubble admission and layered rendering behavior.
- Added advancement, recipe, and FTB Quests toast conversion support.

## 1.0.2

- Fixed textured bubble backgrounds so PNG and nine-slice materials fade in and out with the text.

## 1.0.1

- Fixed the built-in theme IDs to `bubble_anyway:default` and `bubble_anyway:modern`.

## 1.0.0

- Added Forge 1.20.1 support with a high-priority GUI overlay layer.
- Added command, Java server API, server KubeJS API, and client KubeJS API triggers.
- Added anchors, outside-to-inside slide animations, fade-in/fade-out, priorities, replacement, and clearing.
- Added automatic sizing, wrapping, text alignment, formatting, item icons, sounds, and nine-slice PNG backgrounds with guide pixels.
- Added independent X/Y offsets for icons and text, plus `textColor` JSON override support.
- Added client showcase and server-event examples.
- Added reusable partial themes from datapacks and config/bubble_anyway/themes.json, reloaded by `/reload`.
- Added local-first theme resolution, on-demand server fallback, theme-based Java/KubeJS APIs, and `/bubble show theme`.
- Bundled `background.png`, `background_modern.png`, and default theme presets.
