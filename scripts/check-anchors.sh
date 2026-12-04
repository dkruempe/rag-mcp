#!/usr/bin/env bash
# Anchor guard: every relative Markdown link with a #fragment must resolve to a
# heading or an explicit <a id="...">/name="..." anchor in the target file.
# Complements scripts/check-docs.sh, which only checks that the file exists.
# Runs without Maven or network. Exit 0 = clean, 1 = findings.
set -euo pipefail

cd "$(dirname "$0")/.."

python3 - <<'PY'
import os
import re
import sys

ROOT = os.getcwd()
SKIP_DIRS = {".git", "target", "data", "documents", "node_modules", "backup"}
LINK_RE = re.compile(r"\]\(\s*([^)\s]+?)\s*\)")
FENCE = re.compile(r"^\s*(```|~~~)")
HEADING = re.compile(r"^(#{1,6})\s+(.*?)\s*$")
EXPLICIT = re.compile(r'(?:id|name)="([^"]+)"')
REMOTE = ("http://", "https://", "mailto:", "tel:")


def markdown_files():
    for dirpath, dirnames, filenames in os.walk(ROOT):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        for name in sorted(filenames):
            if name.endswith(".md"):
                yield os.path.join(dirpath, name)


def slug(heading):
    """GitHub's heading anchor: lowercase, drop punctuation, spaces to '-'."""
    value = heading.strip().lower().replace("`", "")
    value = re.sub(r"[^\w\s-]", "", value, flags=re.UNICODE)
    return value.strip().replace(" ", "-")


def anchors(path):
    found = set()
    in_fence = False
    with open(path, encoding="utf-8") as handle:
        for line in handle:
            if FENCE.match(line):
                in_fence = not in_fence
                continue
            if in_fence:
                continue
            match = HEADING.match(line)
            if match:
                found.add(slug(match.group(2)))
            found.update(EXPLICIT.findall(line))
    return found


def links(path):
    """Link targets outside fenced code blocks and inline code."""
    text = []
    in_fence = False
    with open(path, encoding="utf-8") as handle:
        for line in handle:
            if FENCE.match(line):
                in_fence = not in_fence
                continue
            if not in_fence:
                text.append(line)
    body = re.sub(r"`[^`\n]*`", "", "".join(text))
    return [m.group(1) for m in LINK_RE.finditer(body)]


cache = {}
findings = []

for source in markdown_files():
    for target in links(source):
        if target.startswith(REMOTE):
            continue
        if target.startswith("#"):
            path, anchor = source, target[1:]
        elif "#" in target:
            relative, _, anchor = target.partition("#")
            path = os.path.normpath(os.path.join(os.path.dirname(source), relative))
        else:
            continue
        if not path.endswith(".md") or not os.path.isfile(path):
            # check-docs.sh owns missing files and absolute targets.
            continue
        if not anchor:
            continue
        if path not in cache:
            cache[path] = anchors(path)
        if anchor not in cache[path]:
            findings.append(
                f"missing anchor: {os.path.relpath(source, ROOT)} -> {target}"
            )

if findings:
    print(f"anchor check FAILED ({len(findings)} findings)")
    for finding in findings:
        print(f"  - {finding}")
    sys.exit(1)

print(f"anchor check OK ({len(cache)} linked files, {sum(len(v) for v in cache.values())} anchors)")
PY
