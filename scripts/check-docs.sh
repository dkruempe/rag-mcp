#!/usr/bin/env bash
# Documentation guard: link resolution, front matter, lifecycle rules.
# Runs without Maven or network. Exit 0 = clean, 1 = findings.
set -euo pipefail

cd "$(dirname "$0")/.."

python3 - <<'PY'
import os
import re
import sys

ROOT = os.getcwd()
SKIP_DIRS = {".git", "target", "data", "documents", ".gitea", "node_modules"}
LINK_RE = re.compile(r"\]\(\s*([^)\s]+)\s*\)")
ABSOLUTE = re.compile(r"^(#|https?:|mailto:|/|[a-z]+:)")
DATE_ARTIFACT = re.compile(r"^(PLAN|REVIEW|AUDIT|DECISION)-|-PLAN\.md$")
STATUSES = {"active", "accepted", "proposed", "superseded", "archived"}

errors = []


def markdown_files():
    for dirpath, dirnames, filenames in os.walk(ROOT):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        for name in sorted(filenames):
            if name.endswith(".md"):
                yield os.path.join(dirpath, name)


def summarize(path):
    return os.path.relpath(path, ROOT)


# 1. relative links must resolve
for path in markdown_files():
    text = open(path, encoding="utf-8").read()
    for match in LINK_RE.finditer(text):
        target = match.group(1)
        if ABSOLUTE.match(target):
            continue
        target = target.split("#", 1)[0]
        if not target:
            continue
        resolved = os.path.normpath(os.path.join(os.path.dirname(path), target))
        if not os.path.exists(resolved):
            errors.append(f"broken link: {summarize(path)} -> {match.group(1)}")

# 2. front matter for every docs/**/*.md
for path in markdown_files():
    if not summarize(path).startswith("docs" + os.sep):
        continue
    text = open(path, encoding="utf-8").read()
    if not text.startswith("---\n"):
        errors.append(f"missing front matter: {summarize(path)}")
        continue
    block = text.split("---\n", 2)[1] if text.count("---\n") >= 2 else ""
    fields = dict(
        line.split(":", 1) for line in block.splitlines() if ":" in line
    )
    fields = {k.strip(): v.strip() for k, v in fields.items()}
    status = fields.get("status", "")
    if status not in STATUSES:
        errors.append(f"invalid status '{status}': {summarize(path)}")
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", fields.get("updated", "")):
        errors.append(f"missing/invalid updated: {summarize(path)}")

# 3. no undated artifacts in the docs root
docs_root = os.path.join(ROOT, "docs")
for name in sorted(os.listdir(docs_root)):
    path = os.path.join(docs_root, name)
    if not os.path.isfile(path) or not name.endswith(".md"):
        continue
    if DATE_ARTIFACT.match(name):
        errors.append(
            f"dated artifact in docs root (move to plans/ or archive/): {name}"
        )

# 4. reachability: hub or the README of the containing folder must link it
def linked_basenames(path):
    if not os.path.exists(path):
        return set()
    text = open(path, encoding="utf-8").read()
    return {
        os.path.basename(m.group(1).split("#", 1)[0])
        for m in LINK_RE.finditer(text)
        if not ABSOLUTE.match(m.group(1))
    }


hub = linked_basenames(os.path.join(docs_root, "README.md"))
folder_index = {}
for dirpath, dirnames, filenames in os.walk(docs_root):
    if "README.md" in filenames and dirpath != docs_root:
        folder_index[dirpath] = linked_basenames(os.path.join(dirpath, "README.md"))


def linked_in_ancestor(path):
    directory = os.path.dirname(path)
    while directory.startswith(docs_root):
        if directory == docs_root:
            return linked_basenames(os.path.join(docs_root, "README.md"))
        if directory in folder_index:
            return folder_index[directory]
        directory = os.path.dirname(directory)
    return set()


for path in markdown_files():
    rel = summarize(path)
    if not rel.startswith("docs" + os.sep) or os.path.basename(path) == "README.md":
        continue
    name = os.path.basename(path)
    if name in hub or name in linked_in_ancestor(path):
        continue
    errors.append(f"not linked from hub or folder README: {rel}")

if errors:
    print(f"docs check FAILED ({len(errors)} findings)")
    for error in errors:
        print(f"  - {error}")
    sys.exit(1)

count = sum(1 for _ in markdown_files())
print(f"docs check OK ({count} markdown files)")
PY
