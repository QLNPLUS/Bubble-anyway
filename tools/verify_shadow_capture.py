"""Validate a real-client BubbleOverlay layout capture; do not infer shadows from a screenshot.

Each JSON capture holds the mod version, loader, mode and three observer snapshots:
SmartClean is a list of bubbles; "True" and "False" hold a test bubble with the authored
shadow toggled. Each bubble has themed, runs[{text,ink,requested,draw}], buttons[bool].
The button array includes every interaction state (standard and custom control faces).
"""
import argparse
import json
from pathlib import Path


def verify(doc):
    themed = {"themed": True, "native": False}[doc["mode"]]
    notices = doc["SmartClean"]
    assert notices and any("smartclean" in "".join(r["text"] for r in b["runs"]).replace(" ","").lower() for b in notices), "real Smart Clean notice missing"
    actual = [r for b in notices for r in b["runs"]]
    assert len({r["ink"] for r in actual}) > 1, "rich text colors missing"
    assert any(r["requested"] for r in actual), "expected an authored drop-shadow request"
    assert any(any("一" <= c <= "龿" for c in r["text"]) for r in actual), "mixed CJK body missing"
    for b in [*notices, doc["True"], doc["False"]]:
        assert b["themed"] is themed and b["runs"], "wrong presentation route"
        for run in b["runs"]:
            assert run["draw"] is (False if themed else run["requested"]), run
    for authored in [True, False]:
        b=doc[str(authored)]
        assert all(r["requested"] is authored for r in b["runs"])
        assert b["buttons"], "expected real controls"
        if themed:
            assert not any(b["buttons"]), "a standard or custom button state requested a drop shadow"
        else:
            assert any(b["buttons"]), "custom native button lost its authored shadow"


if __name__ == "__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("captures",nargs="+",type=Path)
    for path in parser.parse_args().captures:
        verify(json.loads(path.read_text(encoding="utf-8-sig")))
        print(f"PASS: {path.name}")
