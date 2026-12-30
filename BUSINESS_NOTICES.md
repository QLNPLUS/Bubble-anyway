# Gameplay notification adapter (v1)

This is an optional presentation protocol, not a new trade API or a general chat filter. A producer still sends its existing, fully localized Minecraft system message to the same player on the same channel. No extra packet, network registration, Bubble dependency or Sightplane dependency is required in a producer. Never mark ordinary player chat, command output intended for the console, long reports or unrelated notifications.

## Envelope

Start with an unstyled empty literal, append another empty literal with **only** `Style.insertion = "bubbleanyway.notice.v1/<source>/<uuid>"`, and append the **original Component** as the second sibling. The style belongs to the empty sibling, never to visible text. Do not flatten, retranslate, recolor or stringify the original. `source` is a 1–32 character lowercase identifier ([a-z0-9._-]); `uuid` is a canonical lowercase UUID. Generate one UUID per logical event; use the *same* one for its chat/action-bar copies. Do not reuse it for separate events, even with identical text. This marker requests presentation; it is not authorization or authentication.

The client subscribes to *system/game* messages only. The handler resolves translation and text styles on the receiving client, chooses a non-interactive, normal Bubble surface and queues it when possible. It cancels the native copy only on acceptance or for a short-lived duplicate of an accepted event on the same connection. Signed player chat is not subscribed. Custom font, click/hover/insertion, unsupported payload, hidden HUD, active chat input, wrong thread, a message too tall to fit on an empty screen, an overfull queue or disabled gameplay notices all leave the native presentation alone. Business notices contain no buttons or executable actions. Successfully converted chat copies retain one text record in the client log; an actionbar-only event is not logged. This does not add converted lines to vanilla chat scrollback or reconstruct earlier messages when changing the setting. With conversion enabled the bubble replaces the original floating notification; with conversion disabled (or chat input open), chat and actionbar follow vanilla again.

For a notification produced directly inside an existing client GUI rather than sent in a packet, consumers may try the **client-only** optional endpoint `com.bubbleanyway.api.client.BusinessNotices.tryAccept(Object)` with the marked Component. Resolve the method lazily, only on the client. A true result means it was presented; on false, absence or linkage failure, pass the **original unmodified** Component to the existing display method. Never touch client classes on dedicated servers.

## Configuration and scope

`notices.enabled` in Bubble Anyway's client settings defaults to true. The two platforms with the Sightplane appearance adapter (Forge 1.20.1 and NeoForge 1.21.1) expose **Gameplay notification bubbles** in Sightplane Config Mod. With UI Library present that appearance profile controls the setting independently of its skin, Gaussian blur, tint and opacity. Without UI Library the ordinary Bubble renderer and client setting still work. The other four current Bubble builds use their normal renderer. This protocol does not change previously existing Bubble channel handshake requirements for installations using Bubble itself.


### Multiline text and client controls

The final translated components are laid out as one paragraph stream. Hard line breaks (including CRLF), empty lines and styled spans are preserved. Long lines soft-wrap at the available width using Unicode line-break opportunities, with a character-boundary fallback for unbroken words. The same cached line steps determine text painting, plate height, stack admission and control placement. Width and duration remain properties of the individual bubble or theme, not global overrides.

All six platforms accept the client setting `text.lineGap` (default 3, range 0–12). It is a minimum gap between neighboring lines in logical pixels at normal font scale. It scales up or down with the text and does not remove a larger per-message `lineSpacing`; there is no extra gap after the last line. The actual selected font and visible decoration are included in line height separately from the adjustable gap.

On Forge 1.20.1 and NeoForge 1.21.1, open F7 → Bubble Anyway (notifications and text) to adjust spacing, toast categories and fallback, theme IDs and diagnostics. The appearance group contains the optional Sightplane skin, glass settings and gameplay notification switch. Both groups use Config Mod's usual Apply/Cancel semantics. Without Config Mod, edit the corresponding existing files under `config/bubble_anyway/`; no client can override server-side actions or permissions through this screen.

Buttons painted by the Sightplane skin use the library button face and its exactly-once, shadowless label renderer. Authored standalone/custom button faces retain their original state shadow policy; this does not change body text decoration.
