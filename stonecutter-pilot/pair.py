"""Build the isolated Fabric pilot; production target directories are read-only inputs."""
import argparse
import hashlib
import json
import os
import shutil
import subprocess
import zipfile
from pathlib import Path

PILOT = Path(__file__).resolve().parent
REPO = PILOT.parent
VERSIONS = {"1.20.1": 17, "1.21.1": 21}
GRADLE_OPTIONS = ["--console=plain", "--max-workers=2", "--no-daemon"]


def coordinates():
    """Inventory declared product builds, not inferred port or publication status."""
    rows = []
    for project in sorted(REPO.iterdir()):
        path = project / "gradle.properties"
        loader = project.name.split("-")[0]
        if not path.is_file() or loader not in {"fabric", "forge", "neoforge"}:
            continue
        props = {}
        for raw in path.read_text("utf-8").splitlines():
            line = raw.strip()
            if line and not line.startswith("#") and "=" in line:
                key, value = line.split("=", 1)
                props[key] = value
        rows.append({
            "targetProject": project.name,
            "minecraft": props["minecraft_version"],
            "loader": loader,
            "modVersion": props["mod_version"],
            "pilot": project.name in {f"fabric-{version}" for version in VERSIONS},
        })
    return {"schema": 1, "modId": "bubble_anyway", "status": "declared-build-targets", "targets": rows}


def gradle(project, java_home, tasks, offline):
    if not java_home:
        raise ValueError("Specify the required --java home or JAVA17_HOME / JAVA21_HOME / JAVA25_HOME")
    bin_dir = Path(java_home) / "bin"
    if not (bin_dir / ("java.exe" if os.name == "nt" else "java")).is_file():
        raise ValueError(f"Invalid Java home: {java_home}")
    env = dict(os.environ, JAVA_HOME=str(java_home), PATH=str(bin_dir) + os.pathsep + os.environ.get("PATH", ""))
    wrapper = project / ("gradlew.bat" if os.name == "nt" else "gradlew")
    cmd = [*([] if os.name == "nt" else ["sh"]), str(wrapper), *tasks, *GRADLE_OPTIONS, *(["--offline"] if offline else [])]
    print(">", *cmd, flush=True)
    subprocess.run(cmd, env=env, cwd=project, check=True)


def check_migration_base(source, target, files):
    # A later port/notification change in a legacy source must never be overwritten silently.
    pins = json.loads((PILOT / "migration-base.json").read_text("utf-8"))["sha256Utf8Lf"][target]
    if set(pins) != {path.as_posix() for path in files}:
        raise ValueError(f"Unreviewed migration scope: {target}")
    for path in files:
        upstream = source / "src/main/java" / path
        actual = sha256(upstream.read_text("utf-8").encode("utf-8"))
        if actual != pins[path.as_posix()]:
            raise ValueError(f"Legacy input changed: {target}/{path}. Review and port it before updating the pin.")


def stage(version):
    """Overlay the selected Stonecutter export; never replace anything in the source target."""
    target = f"fabric-{version}"
    source = REPO / target
    export = PILOT / "versions" / version / "build/pilot-export"
    shared = PILOT / "src/main/java"
    migrated = {p.relative_to(shared) for p in shared.rglob("*.java")}
    exported = {p.relative_to(export) for p in export.rglob("*.java")}
    if not migrated or exported != migrated:
        raise RuntimeError(f"Export does not match migrated files: {sorted(exported ^ migrated)}")
    check_migration_base(source, target, migrated)
    target_root = (PILOT / "build/targets").resolve()
    stage_dir = target_root / target
    if stage_dir.resolve().parent != target_root:
        raise RuntimeError(f"Unexpected stage directory: {stage_dir}")
    stage_dir.mkdir(parents=True, exist_ok=True)
    for child in ["src", "gradle"]:
        old = stage_dir / child
        if old.exists():
            if old.resolve().parent != stage_dir.resolve():
                raise RuntimeError(f"Refusing to clean redirected directory: {old}")
            shutil.rmtree(old)
    for name in ("build.gradle", "settings.gradle", "gradle.properties", "gradlew", "gradlew.bat", "LICENSE"):
        if (source / name).is_file():
            shutil.copy2(source / name, stage_dir / name)
    shutil.copytree(source / "gradle", stage_dir / "gradle")

    def skip_legacy(folder, names):
        root = source / "src/main/java"
        return {name for name in names if (path := Path(folder) / name).is_relative_to(root)
                and path.relative_to(root) in migrated}

    shutil.copytree(source / "src", stage_dir / "src", ignore=skip_legacy)
    for path in migrated:
        dest = stage_dir / "src/main/java" / path
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(export / path, dest)
    return stage_dir


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def inventory(jar):
    with zipfile.ZipFile(jar) as archive:
        names = [entry.filename for entry in archive.infolist() if not entry.is_dir()]
        if len(names) != len(set(names)):
            raise RuntimeError(f"Duplicate entries: {jar}")
        return {name: sha256(archive.read(name)) for name in names}


def audit(jar, baseline):
    candidate, reference = inventory(jar), inventory(baseline)
    return {
        "candidateSha256": sha256(jar.read_bytes()),
        "baselineSha256": sha256(baseline.read_bytes()),
        "entries": len(candidate),
        "added": sorted(candidate.keys() - reference.keys()),
        "removed": sorted(reference.keys() - candidate.keys()),
        "changed": sorted(k for k in candidate.keys() & reference.keys() if candidate[k] != reference[k]),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for java in (17, 21, 25):
        parser.add_argument(f"--java{java}", default=os.environ.get(f"JAVA{java}_HOME"))
    parser.add_argument("--matrix", action="store_true", help="Read and print declared coordinates only")
    parser.add_argument("--offline", action="store_true", help="Use existing Gradle caches")
    parser.add_argument("--baseline-dir", type=Path, help="Compare to separately captured released jars")
    args = parser.parse_args()
    if args.matrix:
        print(json.dumps(coordinates(), indent=2))
        return
    gradle(PILOT, args.java25, [f":{v}:pilotExport" for v in VERSIONS], args.offline)
    for version, java in VERSIONS.items():
        target = f"fabric-{version}"
        stage_dir = stage(version)
        gradle(stage_dir, getattr(args, f"java{java}"), ["build"], args.offline)
        if args.baseline_dir:
            jars = [p for p in (stage_dir / "build/libs").glob("*.jar")
                    if not p.name.endswith(("-sources.jar", "-dev.jar"))]
            if len(jars) != 1:
                raise RuntimeError(f"Expected one product jar in {stage_dir}; found {jars}")
            report = audit(jars[0], args.baseline_dir / target / jars[0].name)
            evidence = PILOT / "build/qa"
            evidence.mkdir(parents=True, exist_ok=True)
            (evidence / f"{target}-artifact.json").write_text(json.dumps(report, indent=2), "utf-8")
            if any(report[key] for key in ("added", "removed", "changed")):
                raise RuntimeError(f"JAR contents differ from baseline. See {evidence}")


if __name__ == "__main__":
    main()
