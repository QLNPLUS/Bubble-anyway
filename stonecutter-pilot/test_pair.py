"""Run with: python -B -m unittest test_pair"""
import json
import shutil
import tempfile
import unittest
import zipfile
from pathlib import Path

import pair


class TrialContract(unittest.TestCase):
    def test_matrix_is_inventory_not_capability(self):
        matrix = pair.coordinates()
        self.assertEqual(matrix["status"], "declared-build-targets")
        pairs = {(row["loader"], row["minecraft"]) for row in matrix["targets"] if row["pilot"]}
        self.assertEqual(pairs, {("fabric", "1.20.1"), ("fabric", "1.21.1")})
        self.assertEqual(len(matrix["targets"]), len({row["targetProject"] for row in matrix["targets"]}))

    def test_migrated_sources_match_baseline(self):
        files = {f.relative_to(pair.PILOT / "src/main/java") for f in (pair.PILOT / "src/main/java").rglob("*.java")}
        for version in pair.VERSIONS:
            target = f"fabric-{version}"
            pair.check_migration_base(pair.REPO / target, target, files)

    def test_upstream_edit_fails_closed(self):
        qa = pair.PILOT / "build/qa"
        qa.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=qa) as folder:
            target = "fabric-1.20.1"
            source = pair.REPO / target
            dst = Path(folder)
            paths = set(map(Path, json.loads((pair.PILOT / "migration-base.json").read_text())["sha256Utf8Lf"][target]))
            for path in paths:
                relative = Path("src/main/java") / path
                (dst / relative).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(source / relative, dst / relative)
            with (dst / "src/main/java" / sorted(paths)[0]).open("a", encoding="utf-8") as out:
                out.write("\n// hypothetical change on the notification branch\n")
            with self.assertRaisesRegex(ValueError, "Legacy input changed"):
                pair.check_migration_base(dst, target, paths)

    def test_entry_comparison_detects_semantic_change_and_missing_resource(self):
        qa = pair.PILOT / "build/qa"
        qa.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=qa) as folder:
            first, second = [Path(folder) / name for name in ("baseline.jar", "candidate.jar")]
            with zipfile.ZipFile(first, "w") as jar:
                jar.writestr("Example.class", b"original")
                jar.writestr("fabric.mod.json", b"{}")
            with zipfile.ZipFile(second, "w") as jar:
                jar.writestr("Example.class", b"changed")
            report = pair.audit(second, first)
            self.assertEqual(report["changed"], ["Example.class"])
            self.assertEqual(report["removed"], ["fabric.mod.json"])


if __name__ == "__main__":
    unittest.main()
