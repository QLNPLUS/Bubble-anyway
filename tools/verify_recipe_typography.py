"""Check real Forge/NeoForge recipe-toast observer JSON, not inferred screenshot styling.

Pass a fixed Forge or NeoForge receipt; optionally pass --native for standalone
Forge. The observer captures the Component that was measured/drawn plus the
resolved shadow bit. Unlike a generic notification smoke test, this requires
an actual vanilla recipe title, with a theme that explicitly requested bold.
"""
import argparse
import json
from pathlib import Path


def verify(receipt, native=False):
    row = receipt["recipe"]
    neo = "richRuns" in row
    assert row["themeActive" if neo else "themed"] is not native
    runs = row["richRuns" if neo else "runs"]
    title = next(r for r in runs if r["text"] == "New Recipes Unlocked!")
    assert any(r["text"].strip() == "Check your recipe book" for r in runs)
    assert title["sourceBold"] and title["sourceShadow" if neo else "requested"]
    assert title["color" if neo else "ink"] & 0xffffff == 0x55ffff
    for r in runs:
        assert r["bold"] == (native and r["sourceBold"]), r
        assert r["shadow" if neo else "draw"] == (native and r["sourceShadow" if neo else "requested"]), r


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("receipt", type=Path)
    parser.add_argument("--native", action="store_true")
    args = parser.parse_args()
    verify(json.loads(args.receipt.read_text("utf-8")), args.native)
