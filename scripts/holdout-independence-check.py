#!/usr/bin/env python3
"""Guard the independent holdout and its frozen manifest.

Checks, without a corpus or network:

1. Both frozen holdout YAML files exist and match the SHA-256 manifest, and
   the test-resource mirror is byte-identical.
2. ``questions-holdout-new.yaml`` uses only the validated evaluation schema,
   has 160 unique questions with the frozen product quotas and 10 German
   paraphrases, and uses only allowed categories.
3. Its ids and normalized question texts do not occur in any development or
   tuning evaluation set (all other ``*.yaml`` question sets under
   ``src/main/resources/eval`` and ``src/test/resources/eval``) nor in the
   historical overlapping holdout.

Exit 0 when every check passes, 1 on a finding, 2 on a missing/broken input.
"""
from __future__ import annotations

import hashlib
import json
import os
import re
import sys
import unicodedata
from pathlib import Path

try:
    import yaml  # type: ignore
except ImportError:  # pragma: no cover - fallback keeps the CI guard stdlib-only
    yaml = None

ROOT = Path(__file__).resolve().parent.parent
MAIN = ROOT / "src" / "main" / "resources" / "eval"
TEST = ROOT / "src" / "test" / "resources" / "eval"
HOLDOUT = MAIN / "holdout"
TEST_HOLDOUT = TEST / "holdout"
OLD_NAME = "questions-holdout.yaml"
NEW_NAME = "questions-holdout-new.yaml"
MANIFEST_NAME = "holdout.sha256"

PRODUCT_QUOTAS = {
    "spring-boot": 15,
    "spring-batch": 10,
    "postgresql": 13,
    "docker": 10,
    "kubernetes": 10,
    "maven": 8,
    "gradle": 8,
    "junit": 8,
    "typescript": 8,
    "home-assistant": 13,
    "clean-code": 5,
    "db2-luw": 13,
    "zos": 8,
    "db2-zos": 4,
    "cics": 11,
    "cobol": 10,
    "hlasm": 6,
}
CATEGORIES = {
    "identifier", "en-natural", "de-paraphrase", "table", "code", "error",
    "multi-page", "syntax", "heading",
}
ALLOWED_KEYS = {
    "id", "question", "category", "source", "product", "external_id",
    "title_regex", "heading_contains", "must_contain_terms", "activate_via",
}
REQUIRED_KEYS = {
    "id", "question", "category", "source", "product", "heading_contains",
    "must_contain_terms",
}


def fail(message: str, code: int = 1) -> None:
    print(f"holdout independence: {message}", file=sys.stderr)
    raise SystemExit(code)


def normalize(value: str | None) -> str:
    return re.sub(r"\s+", " ", unicodedata.normalize("NFKC", value or "").lower()).strip()


def unquote_scalar(raw: str) -> str:
    raw = raw.strip()
    if not raw:
        return ""
    if len(raw) >= 2 and raw[0] == "'" and raw[-1] == "'":
        return raw[1:-1].replace("''", "'")
    if len(raw) >= 2 and raw[0] == '"' and raw[-1] == '"':
        try:
            return json.loads(raw)
        except ValueError:
            return raw[1:-1]
    comment = re.search(r"\s+#", raw)
    if comment:
        raw = raw[:comment.start()].rstrip()
    return raw


def parse_entries_fallback(path: Path) -> list[dict]:
    """Parse the small question-list YAML subset used by eval sets.

    This is only a fallback when PyYAML is unavailable (for example on a bare
    CI runner). All current eval sets keep each scalar on one line.
    """
    entries: list[dict] = []
    current: dict | None = None
    in_terms = False
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.rstrip()
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        item = re.match(r"^(\s*)-\s+([A-Za-z_][A-Za-z0-9_]*):\s*(.*)$", line)
        if item:
            key, val = item.group(2), item.group(3)
            if key == "id":
                current = {}
                entries.append(current)
            if current is None:
                continue
            if key == "must_contain_terms":
                if val.strip():
                    current[key] = []
                else:
                    current[key] = []
                    in_terms = True
            else:
                current[key] = unquote_scalar(val)
                in_terms = False
            continue
        field = re.match(r"^\s+([A-Za-z_][A-Za-z0-9_]*):\s*(.*)$", line)
        if field and current is not None:
            key, val = field.group(1), field.group(2)
            if key == "must_contain_terms":
                if val.strip() == "[]":
                    current[key] = []
                    in_terms = False
                elif val.strip().startswith("[") and val.strip().endswith("]"):
                    current[key] = [unquote_scalar(part) for part in val.strip()[1:-1].split(",") if part.strip()]
                    in_terms = False
                elif val.strip():
                    current[key] = [unquote_scalar(val)]
                    in_terms = False
                else:
                    current[key] = []
                    in_terms = True
            else:
                current[key] = unquote_scalar(val)
                in_terms = False
            continue
        term = re.match(r"^\s*-\s+(.*)$", line)
        if term and current is not None and in_terms:
            current.setdefault("must_contain_terms", []).append(unquote_scalar(term.group(1)))
    return entries


def load_entries(path: Path) -> list[dict]:
    if yaml is not None:
        try:
            doc = yaml.safe_load(path.read_text(encoding="utf-8")) or {}
        except Exception as exc:  # malformed YAML is a hard input error
            fail(f"cannot parse {path.relative_to(ROOT)}: {exc}", 2)
        if isinstance(doc, dict) and isinstance(doc.get("questions"), list):
            return [item for item in doc["questions"] if isinstance(item, dict)]
        return []
    return parse_entries_fallback(path)


def read_manifest(path: Path) -> dict[str, str]:
    if not path.is_file():
        fail(f"missing manifest {path.relative_to(ROOT)}", 2)
    entries: dict[str, str] = {}
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split()
        if len(parts) != 2 or not re.fullmatch(r"[0-9a-f]{64}", parts[0]):
            fail(f"malformed manifest line in {path.relative_to(ROOT)}: {line!r}", 2)
        digest, name = parts
        if name in entries:
            fail(f"duplicate manifest entry {name} in {path.relative_to(ROOT)}", 2)
        entries[name] = digest
    return entries


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def check_frozen() -> list[dict]:
    for name in (OLD_NAME, NEW_NAME):
        if not (HOLDOUT / name).is_file():
            fail(f"missing {HOLDOUT.relative_to(ROOT) / name}", 2)
        if not (TEST_HOLDOUT / name).is_file():
            fail(f"missing {TEST_HOLDOUT.relative_to(ROOT) / name}", 2)

    manifest = read_manifest(HOLDOUT / MANIFEST_NAME)
    if set(manifest) != {OLD_NAME, NEW_NAME}:
        fail(f"manifest must list exactly {OLD_NAME} and {NEW_NAME}: {sorted(manifest)}")
    for name, expected in manifest.items():
        actual = sha256(HOLDOUT / name)
        if actual != expected:
            fail(f"SHA-256 drift for {name}: expected {expected}, got {actual}")

    test_manifest = TEST_HOLDOUT / MANIFEST_NAME
    if not test_manifest.is_file():
        fail(f"missing {test_manifest.relative_to(ROOT)}", 2)
    if test_manifest.read_bytes() != (HOLDOUT / MANIFEST_NAME).read_bytes():
        fail("test-resource holdout manifest differs from main manifest")
    for name in (OLD_NAME, NEW_NAME):
        if (TEST_HOLDOUT / name).read_bytes() != (HOLDOUT / name).read_bytes():
            fail(f"test-resource mirror differs for {name}")
    return load_entries(HOLDOUT / NEW_NAME)


def validate_new(entries: list[dict]) -> None:
    if len(entries) != 160:
        fail(f"new holdout has {len(entries)} questions, expected 160")
    ids: set[str] = set()
    texts: set[str] = set()
    quotas: dict[str, int] = {}
    categories: dict[str, int] = {}
    for index, question in enumerate(entries, 1):
        unknown = set(question) - ALLOWED_KEYS
        if unknown:
            fail(f"question {index} has unknown keys {sorted(unknown)}")
        missing = REQUIRED_KEYS - set(question)
        if missing:
            fail(f"question {index} is missing {sorted(missing)}")
        for field in ("id", "question", "category", "source", "product",
                      "heading_contains"):
            if not isinstance(question.get(field), str) or not question[field].strip():
                fail(f"question {index} has invalid {field}")
        category = question["category"]
        if category not in CATEGORIES:
            fail(f"question {question['id']} has invalid category {category!r}")
        product = question["product"]
        if product not in PRODUCT_QUOTAS:
            fail(f"question {question['id']} has undeclared product {product!r}")
        external = question.get("external_id")
        regex = question.get("title_regex")
        if bool(isinstance(external, str) and external.strip()) == bool(
                isinstance(regex, str) and regex.strip()):
            fail(f"question {question['id']} must have exactly one target locator")
        terms = question.get("must_contain_terms")
        if (not isinstance(terms, list) or not terms
                or any(not isinstance(term, str) or not term.strip() for term in terms)):
            fail(f"question {question['id']} has invalid must_contain_terms")
        if category != "de-paraphrase" and not question["question"].strip().endswith("?"):
            fail(f"question {question['id']} is not phrased as a question")
        qid = question["id"].strip()
        if qid in ids:
            fail(f"duplicate question id {qid}")
        ids.add(qid)
        text = normalize(question["question"])
        if text in texts:
            fail(f"duplicate question text for {qid}")
        texts.add(text)
        quotas[product] = quotas.get(product, 0) + 1
        categories[category] = categories.get(category, 0) + 1
    if quotas != PRODUCT_QUOTAS:
        fail(f"product quotas differ: expected {PRODUCT_QUOTAS}, got {quotas}")
    if categories.get("de-paraphrase") != 10:
        fail(f"expected 10 de-paraphrase questions, got {categories.get('de-paraphrase', 0)}")


def check_overlap(new_entries: list[dict]) -> None:
    dev_ids: set[str] = set()
    dev_texts: set[str] = set()
    files = 0
    entries = 0
    for root in (MAIN, TEST):
        if not root.is_dir():
            fail(f"missing eval directory {root.relative_to(ROOT)}", 2)
        for path in sorted(root.rglob("*.yaml")):
            relative = path.relative_to(root)
            if "holdout" in relative.parts:
                continue
            files += 1
            for question in load_entries(path):
                if not isinstance(question, dict):
                    continue
                entries += 1
                qid = question.get("id")
                if isinstance(qid, str) and qid.strip():
                    dev_ids.add(qid.strip())
                text = question.get("question")
                if isinstance(text, str) and text.strip():
                    dev_texts.add(normalize(text))

    old_entries = load_entries(HOLDOUT / OLD_NAME)
    old_ids = {str(q.get("id", "")).strip() for q in old_entries if q.get("id")}
    old_texts = {normalize(q.get("question")) for q in old_entries if q.get("question")}

    new_ids = {q["id"].strip() for q in new_entries}
    new_texts = {normalize(q["question"]) for q in new_entries}

    id_overlap = sorted(new_ids & (dev_ids | old_ids))
    text_overlap = sorted(new_texts & (dev_texts | old_texts))
    if id_overlap:
        fail(f"{len(id_overlap)} new holdout ids overlap existing sets: {id_overlap[:5]}")
    if text_overlap:
        fail(f"{len(text_overlap)} new holdout questions overlap existing sets: {text_overlap[:3]}")
    print(
        "holdout independence: 160 unique questions, quotas OK, 0 id/text overlap "
        f"with {len(dev_ids)} development ids in {files} files ({entries} entries) "
        f"and the {len(old_ids)}-question historical holdout; frozen hashes OK"
    )


def main() -> int:
    new_entries = check_frozen()
    validate_new(new_entries)
    check_overlap(new_entries)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
