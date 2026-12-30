# Bubble Anyway

Universal high-priority information bubbles for Minecraft commands, server
events, and KubeJS. The six loader projects share one bubble model, text layout and control style.
See [multiversion development](multiversion/README.md) for source ownership,
the optional Stonecutter generator and per-target verification.

## Included Versions

- `forge-1.19.2`
- `forge-1.20.1`
- `neoforge-1.21.1`
- `neoforge-1.26.1.2`
- `fabric-1.20.1`
- `fabric-1.21.1`

Each version includes the built-in nine-slice backgrounds and default theme
configuration. Themes are copied to the instance config directory on first
startup and existing user files are preserved.

## Development version 1.8.0

All six loader targets build as version 1.8.0. Their actual supported game
versions, Java requirements and optional appearance integration are:

| Minecraft | Loader | Java | Optional Sightplane appearance |
|---|---|---|---|
| 1.19.2 | Forge 43.4.0 | 17 | Native only |
| 1.20.1 | Forge 47.2.19 (build), 47.4.20 (integration test) | 17 | Yes |
| 1.20.1 | Fabric Loader 0.15.11 / API 0.92.2 | 17 | Native only |
| 1.21.1 | Fabric Loader 0.16.5 / API 0.116.17 | 21 | Native only |
| 1.21.1 | NeoForge 21.1.248 | 21 | Yes |
| 26.1.2 | NeoForge 26.1.2.84 | 25 | Native only |

The final folder is named neoforge-1.26.1.2 for historical continuity.
Native presentation and authored textures are preserved across loaders. Every
version caches prepared layout and admission until relevant changes, and builds
action rows using equal widths, fixed gaps and safe wrapping/label shortening.
Custom button widths remain useful for preferred automatic bubble sizing.

On the two supported platforms the Sightplane UI Library is optional. Install
the matching library on the client to use shared typography, panel and button
surfaces, and real Gaussian filtering. The Sightplane host is not required.
With matching Sightplane Config Mod, F7 > Bubble Anyway edits the local
appearance in a draft; Apply saves, Cancel discards. The command
/bubbleui sightplane false restores the original appearance. Servers and
unsupported loader versions require no Sightplane component.

To independently check row bounds and equal allocation, compile
tools/RowsCheck.java together with the shared file
multiversion/src/main/java/com/bubbleanyway/client/BubbleControlRows.java using javac -d
with a temporary output folder; invoke com.bubbleanyway.client.RowsCheck.
All six wrappers consume this one implementation. No generated or test artifacts belong
in the product JAR.

## Build

Run the following from the desired version directory:

```powershell
.\gradlew.bat build --offline
```

The NeoForge 1.26.1.2 development setup may require the existing offline
artifact fallback when Minecraft artifacts are not available from the network.

## License

All Rights Reserved. See [LICENSE](LICENSE).
