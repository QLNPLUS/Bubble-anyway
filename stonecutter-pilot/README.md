# Bubble Anyway: two-target Stonecutter experiment

This sub-build is opt-in. The original six loader projects and their release jobs are unchanged. The pilot is not a new version of the mod and is not a runtime dependency.

## Scope

The Fabric 1.20.1 and 1.21.1 targets exercise a shared layout class (`BubbleControlRows`), two shared domain types (`BubbleControl`, `BubbleControlStyle`), and a real mapping/API change in the advancement-toast accessor (`Advancement` → `AdvancementEntry`). The other classes and all assets, translations, metadata, mappings and remapping rules come unchanged from the corresponding product target. Editing this pilot does **not** modify the normal six builds. A checked migration manifest rejects an upstream change to any of the four legacy inputs until its new behavior has been reviewed; it is never overwritten silently.

The generator reads the tagged Java in `src/main/java` and exports the selected sources into each node's `versions/<MC>/build/pilot-export/`. The script rejects missing/extra sources before replacing **only** the corresponding legacy files in a disposable project under `build/targets/<target>/`. Each node then builds an ordinary, installable Fabric jar with the target's original wrapper and pinned Loom. This deliberately tests shared code without loading two different Loom versions in one Gradle classloader.

| Step | Gradle | JVM | Loader and mappings |
|---|---|---|---|
| Generate both Fabric source sets | 9.8.0, official checksum pinned | 25 | Stonecutter 0.10.2, no game classes |
| Build Fabric 1.20.1 | 8.8 | 17 | Loom 1.6.12, Loader 0.15.11, Yarn build.10, Fabric API 0.92.2+1.20.1 |
| Build Fabric 1.21.1 | 8.8 | 21 | Loom 1.7.4, Loader 0.16.5, Yarn build.3, Fabric API 0.116.17+1.21.1 |

Tool sources: [Stonecutter Plugin Portal](https://plugins.gradle.org/plugin/dev.kikugie.stonecutter), [Gradle 9.8.0 distribution checksum](https://services.gradle.org/distributions/gradle-9.8.0-bin.zip.sha256). Stonecutter 0.10.2 itself rejects Java 21 and Gradle 9.2.1 (minimum Gradle 9.7.0). This must not cause a Java or Gradle upgrade for players or the existing releases.

## Reproduce

Run from this directory, with Python 3.9+ and `JAVA17_HOME`, `JAVA21_HOME`, `JAVA25_HOME` pointing to those JDKs:

```
python -B -m unittest test_pair
python pair.py --matrix
python pair.py
```

With dependencies already cached, use `--offline`. To verify against existing release jars, add `--baseline-dir <folder>` containing `fabric-1.20.1/bubble_anyway-1.7.0.jar` and `fabric-1.21.1/bubble_anyway-1.7.0.jar`. Do not reuse a candidate as its own baseline. Run the untouched control builds using the original wrappers in the two repository-root Fabric directories. The pilot does not accept publication arguments, share a release output directory, or store a dependency in a QA workspace.

Outputs are at `build/targets/<target>/build/libs/`. Archive SHA-256 distinguishes zip packaging; the comparison also records entry-by-entry content differences, including class files and metadata. Generated sources need never be committed. Put local game sessions, images, evidence and logs under `build/qa/` only.

## Compatibility is a separate concern

`python -B -m unittest test_pair
python pair.py --matrix` reads the actual six product directories, not a hand-maintained list of supported releases. Its status **declared-build-targets** says nothing about publication or runtime validation. Use **Minecraft version + loader** as the join key across independently released mods. Then intersect the separately versioned capability, dependency range and environment (client/server). Record build, runtime and publication results separately. Missing an optional partner should retain the native notification path, not suppress unrelated target releases.

Before replacing any production source, port current notification changes to the shared sources, repeat the no-addon / Bubble / optional UI comparisons on the declared intersections, and review the remaining loader-specific network, lifecycle and rendering differences. Do not merge or roll out this trial merely because a source file was generated successfully.

## Recorded pilot result (production baseline 34c2515)

| Target | Release and candidate SHA-256 (identical) | Jar entries |
|---|---|---:|
| Fabric 1.20.1 | b42a6c59d7816391f287f8ed6a3fd5ba46a5ac18174a9dcb57446e014a55d834 | 84 |
| Fabric 1.21.1 | 105e426b8c1a1978ab020dea09d5df3a23bf487b533a736e63119df8387b1665 | 82 |

For each released control and each freshly generated candidate, a separate local dedicated server booted, a real Fabric client joined and the server issued `/bubble show` for that player. Each client observed the actual render callback with one active bubble (four sessions total). This verifies the narrow Fabric experiment, not unrelated targets, optional Sightplane styling or the new business-notice API.
