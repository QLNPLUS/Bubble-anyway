# AGENTS.md

## Repository layout

Every loader/Minecraft adapter lives in its own folder on the single `main` branch
(`D:\projects\Bubble-anyway`). There are no per-version branches or worktrees, so "version branch"
below means one of these folders:

| Version folder | Loader | Minecraft | JDK |
|---|---|---|---|
| `forge-1.20.1` | Forge 47.2.19 | 1.20.1 | 17 |
| `forge-1.19.2` | Forge 43.4.0 | 1.19.2 | 17 |
| `fabric-1.20.1` | Fabric Loader 0.15.11 (Fabric API 0.92.2) | 1.20.1 | 17 |
| `fabric-1.21.1` | Fabric Loader 0.16.5 (Fabric API 0.116.17) | 1.21.1 | 21 |
| `neoforge-1.21.1` | NeoForge 21.1.248 | 1.21.1 | 21 |
| `neoforge-1.26.1.2` | NeoForge 26.1.2.84 | 26.1.2 | 25 |

`main/` holds shared documentation and `tools/` holds repository scripts; neither folder is built.

## Primary version

`forge-1.20.1` is the primary version folder. New behavior is developed, built, and smoke tested
there first.

## Build and smoke test

- Build: run `gradlew build` (Windows: `gradlew.bat build`) inside the version folder.
- Smoke test: run `gradlew runServer` inside the version folder and wait for the normal `Done` line.
- Product jars land in `<version folder>/build/libs/`.
- Run one Gradle build at a time; concurrent builds in different folders compete for the same
  daemon and toolchain.
- Use the JDK from the table above. Gradle toolchains resolve it automatically once it is installed
  (for example `C:\Program Files\Java\jdk-17`).

## Propagation between versions

Changes to the shared bubble model, text wrapping and control layout belong exclusively in
`multiversion/src/main/java`; every target consumes that canonical source. Validate the primary
Forge target first, then the rest of the matrix. For loader-specific APIs, port only corresponding
adapter changes and keep JSON keys, network payloads and docs aligned. See `multiversion/README.md`. Never rewrite a change per version, and never bump the version of a folder
that is not part of the release being prepared.

## Release tags

Tags are created on `main` after a version folder has been built and smoke tested:

- `v<version>` for the default/primary line (for example `v1.4.0`);
- `<version folder>-v<version>` when a release belongs to one specific folder (for example
  `neoforge-26.1.2-v1.4.0`).

Each version folder carries its own `CHANGELOG.md` and `gradle.properties` `mod_version`; update
both together for every folder included in a release.

## Generated files

Do not commit `build/`, `run/`, `.gradle/`, or the local scratch folders (`.tmp-*-sources/`,
`diagnostics-reports/`, `neoforge-1.21.1/net/`, `neoforge-1.21.1/patches/`).
