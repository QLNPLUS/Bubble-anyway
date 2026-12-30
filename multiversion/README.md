# Bubble Anyway multiversion development

**Change product behavior once, not six times.** The canonical Java files in `src/main/java` cover the bubble specification and parser, control model/styling, row allocation, theme defaults and text wrapping. All six product builds read them; do not paste them back into a loader's `src/main/java`. API mappings, network payloads, rendering hooks and optional integrations are still owned by their loader adapters. Do not add a preprocessor conditional when ordinary shared Java is sufficient.

### Two equivalent development paths

* Edit common code here or loader code in its original project. For normal IDE, release CI, and incremental work, the target's usual `gradlew build` still suffices. No Stonecutter install, Java 25 or cross-loader Gradle plugin upgrade is required for that path.
* To test preprocessing, use the pinned Stonecutter 0.10.2 generator (separate Gradle 9.8.0 / Java 25). Each node is named for **loader and MC version**. It exports only applicable sources, then the original product wrapper builds the ordinary installable JAR. Fabric includes a mapping-dependent advancement accessor. The wrapper-only adapters for this one file are checked against the active, generated code to catch drift. No runtime dependency is added and no publication task is called.
* Do not copy generated files to the repository. Keep QA data in the local `multiversion/build/qa`; checkout the whole repository, not an individual target directory.

From here, with Python 3.9+ and `JAVA17_HOME`, `JAVA21_HOME`, `JAVA25_HOME` as appropriate:

```text
python -B -m unittest test_build
python -B build.py --matrix
python -B build.py --generate-only
python -B build.py fabric-1.21.1
python -B build.py --offline --baseline-root <separate-baseline-checkout>
```

Without node arguments all six build serially. Normal incremental Gradle inputs still apply; only selected nodes build. The committed [targets.json](targets.json) is the machine-readable snapshot; regenerate it from `--matrix` when target metadata changes. The matrix is read from each target's real properties, not guessed from directory names; `neoforge-1.26.1.2` really targets MC 26.1.2. Build compatibility, game-tested compatibility, loader presence and public release status are different facts. For a new target, select by (MC version, loader), declare its Java level, compare only overlapping optional integration capabilities, and add runtime coverage before advertising support.

For migration comparison, first build the untouched baseline commit in a **separate** checkout with its original wrappers. `--baseline-root` compares all entries and records both complete SHA-256 hashes. Both Forge Gradle scripts write the wall-clock time into `Implementation-Timestamp`. Only that exact manifest field (after independently checking its format) may differ in Forge; other metadata, every class and every resource are checked without exclusions. ZIP order/timestamps are reported by the whole-archive hashes rather than mistaken for changed classes.
