# Bubble Anyway 1.7.0 — NeoForge 1.21.1 acceptance

This is the NeoForge port of the primary Forge 1.20.1 target. It builds with the pinned NeoForge 21.1.248 toolchain on JDK 21. Runtime checks below were performed in Minecraft 1.21.1 / NeoForge 21.1.248. No Sightplane dependency is required to compile the mod or run a dedicated server.

## Reproduce the visible behavior

1. Start a clean client with Bubble Anyway only, open a test world and send a bubble with `/bubble show @s {"id":"field","text":"Survey complete","icon":"minecraft:compass","duration":-1,"controls":[{"id":"ok","text":"Confirm","closeOnPress":true}]}`. The original appearance should be visible. Open a screen to use the cursor; a grabbed gameplay mouse deliberately cannot activate a button.
2. Add the NeoForge 1.21.1 Sightplane UI Library and repeat. A standard notification should adopt the shared font, hairline frame, spacing, and button surface without installing the Sightplane host. Open a screen and activate the control. Author-supplied custom fills and texture art should not be restyled.
3. With two active notifications, use `/bubbleui sightplane false` and then `/bubbleui sightplane true`. Existing notifications must change immediately, and the local choice must persist in `config/bubble_anyway/sightplane-appearance.toml`. Change the UI library font size and density; the text must reflow and the control hitboxes must match. Reload resources; no stale font, texture or placement should survive.
4. In a test world, grant an unearned Stone Age advancement and the oak plank recipe. Both real game Toasts should appear as their respective Bubble Anyway themes. No third-party quests mod is necessary for this check.
5. At 2560×1440 / GUI 3, send fourteen distinct notifications with a 210-unit width, a chest icon, a wrapped two-part message and one control, all using the same upper-left anchor. Remove one entry, replace an ID, resize, and clear. Check that the next waiting entry is admitted, no duplicates appear, and click callbacks remove exactly the intended notification.

## Measurement boundary

The A/B comparison measures only the render thread's BubbleOverlay.renderTop callback, not whole-game FPS or GPU time. After the layout settles, record 60 callbacks each for one bubble and for the saturated queue. Track elapsed nanoseconds, allocated bytes on the render thread, full layout constructions, and queue admission trials. Compare the same viewport, GUI scale, world, notification content, and active/waiting counts. Performance counters and the private test observer are not part of the product JAR.

## Gaussian and configuration

Open F7 > Bubble Anyway with the UI Library and Config Mod installed. Toggle Gaussian in a draft and Cancel; the file and rendered settings must remain unchanged. Toggle and Apply; the owner creates a byte-for-byte backup and updates the live appearance. Compare the same scene with filtering on and off: the scene behind the exact panels becomes blurred while outside their bounds remains unchanged. Static panels must perform one cropped three-pass batch total. An animated notification must blend its own scene alpha using one shared continuous capture per overlay pass. Without UI Library, no capture or dependency is required. The existing Config Mod shows its generic preview for third-party owners; draft values do not modify live gameplay until Apply.
