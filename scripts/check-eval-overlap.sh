#!/usr/bin/env bash
# Read-only report: the frozen 240-question holdout was sampled from the
# top-level development eval sets, so its IDs also occur in development sets.
# This script prints the overlap and always exits 0 (report only); it does not
# modify the frozen YAML or SHA manifest.
#
# Development sets mirror scripts/build-holdout.py: top-level questions-*.yaml
# excluding names containing coverage, typo, answerability, intent-negative or
# holdout.
set -euo pipefail

cd "$(dirname "$0")/.."

python3 - <<'PY'
import glob
import os
import re

ROOT = "src/main/resources/eval"
HOLDOUT = os.path.join(ROOT, "holdout", "questions-holdout.yaml")
EXCLUDE = ("coverage", "typo", "answerability", "intent-negative", "holdout")
ID_RE = re.compile(r"^\s*-?\s*id:\s*['\"]?([^'\"#\s]+)['\"]?\s*(?:#.*)?$")


def ids(path):
    found = []
    with open(path, encoding="utf-8") as handle:
        for line in handle:
            match = ID_RE.match(line)
            if match:
                found.append(match.group(1))
    return found


if not os.path.isfile(HOLDOUT):
    raise SystemExit(f"eval overlap: missing {HOLDOUT}")

holdout_ids = ids(HOLDOUT)
holdout_set = set(holdout_ids)
overlaps = []
entries = 0
for path in sorted(glob.glob(os.path.join(ROOT, "questions-*.yaml"))):
    name = os.path.basename(path)
    if any(token in name for token in EXCLUDE):
        continue
    dev_ids = set(ids(path))
    shared = sorted(dev_ids & holdout_set)
    if shared:
        overlaps.append((name, len(shared)))
        entries += len(shared)

all_overlap_ids = set()
for path in sorted(glob.glob(os.path.join(ROOT, "questions-*.yaml"))):
    name = os.path.basename(path)
    if any(token in name for token in EXCLUDE):
        continue
    all_overlap_ids.update(set(ids(path)) & holdout_set)

print(f"eval overlap: holdout {len(holdout_set)} unique ids ({len(holdout_ids)} rows)")
print(f"eval overlap: {len(all_overlap_ids)} holdout ids occur in development sets "
      f"({entries} overlapping entries across {len(overlaps)} files)")
for name, count in overlaps:
    print(f"  {name}: {count}")
print("eval overlap: report only; holdout is an internal validation subset, "
      "not an independent holdout")
PY
