#!/usr/bin/env python3
"""Compare pre-W2 and post-W2 eval captures for byte-identity.

Only questions whose post-W2 `tableBranchActive` is false are compared. They
must have identical chunk ids, scores and branch ranks. Intent transitions
(prefilter=true -> final=false) are reported separately, not failed.
"""
import argparse
import json
import sys
from pathlib import Path

KEYS = ("chunkIds", "scores", "keywordRanks", "vectorRanks")


def load_dir(path):
    files = sorted(Path(path).glob("*.json"))
    if not files:
        sys.exit(f"table-branch-diff: no *.json in {path}")
    return {p.stem: json.load(open(p, encoding="utf-8")) for p in files}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--capture", required=True, help="pre-W2 capture directory")
    parser.add_argument("--current", required=True, help="post-W2 capture directory")
    args = parser.parse_args()
    before = load_dir(args.capture)
    after = load_dir(args.current)
    failures = []
    transitions = []
    compared = 0
    for set_name, current in after.items():
        previous = before.get(set_name)
        if previous is None:
            failures.append(f"{set_name}: missing in capture")
            continue
        old = {item["id"]: item for item in previous}
        for item in current:
            if item.get("tableBranchActive", False):
                continue
            base = old.get(item["id"])
            if base is None:
                failures.append(f"{set_name}/{item['id']}: missing in capture")
                continue
            compared += 1
            for key in KEYS:
                if item.get(key) != base.get(key):
                    failures.append(f"{set_name}/{item['id']}: {key} differs")
            if base.get("tableIntentPrefilter") and not item.get("tableIntentFinal", True):
                transitions.append(f"{set_name}/{item['id']}: prefilter true -> final false")
    for line in transitions:
        print(f"table-branch-diff: transition {line}")
    if failures:
        for line in failures:
            print(f"table-branch-diff: {line}", file=sys.stderr)
        sys.exit(1)
    print(f"table-branch-diff: {compared} inactive questions byte-identical")


if __name__ == "__main__":
    main()
