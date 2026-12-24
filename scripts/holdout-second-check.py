#!/usr/bin/env python3
"""Guard the second independent holdout (2026-12-24) and its frozen manifest.

Corpus-free checks run in CI:

1. Both YAML files exist under src/main/resources/eval/holdout and the test
   mirror, match holdout-second.sha256, and the mirror bytes are identical.
2. questions-holdout-second.yaml uses the validated evaluation schema:
   >=200 unique questions, unique ids and normalized texts, known categories,
   known products, exactly one target locator, non-empty must_contain_terms,
   and a question mark for every non-German question.
3. Zero id and normalized-text overlap against every other eval YAML (dev sets,
   the existing 160-question holdout, and the 240-question historical holdout).
4. answerability-negatives-second.yaml probes are well formed and disjoint from
   the existing negative probes and from the positive questions.
"""
from __future__ import annotations

import hashlib
import importlib.util
import json
import sys
import unicodedata
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MAIN = ROOT / "src" / "main" / "resources" / "eval"
TEST = ROOT / "src" / "test" / "resources" / "eval"
HOLDOUT = MAIN / "holdout"
TEST_HOLDOUT = TEST / "holdout"
POS_NAME = "questions-holdout-second.yaml"
NEG_NAME = "answerability-negatives-second.yaml"
MANIFEST = "holdout-second.sha256"

CATEGORIES = {
    "identifier", "en-natural", "de-paraphrase", "table", "code", "error",
    "multi-page", "syntax", "heading",
}
PRODUCTS = {
    "spring-boot", "spring-batch", "postgresql", "docker", "kubernetes", "maven",
    "gradle", "junit", "typescript", "home-assistant", "clean-code", "db2-luw",
    "zos", "db2-zos", "cics", "cobol", "hlasm",
}
PROBE_KINDS = {"off-corpus", "near-miss", "ambiguous", "wrong-product",
               "insufficient-evidence"}
QUESTION_KEYS = {
    "id", "question", "category", "source", "product", "external_id",
    "title_regex", "heading_contains", "must_contain_terms", "activate_via",
}
PROBE_KEYS = {"id", "question", "kind", "lang", "product", "anchor_terms", "why"}
MIN_QUESTIONS = 200
MIN_PROBES = 20


def fail(msg: str, code: int = 1) -> None:
    print(f"holdout second: {msg}", file=sys.stderr)
    raise SystemExit(code)


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def _load_parse_helpers():
    spec = importlib.util.spec_from_file_location(
        "holdout_independence", ROOT / "scripts" / "holdout-independence-check.py")
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)  # module guards main under __main__
    return mod


def read_manifest(path: Path) -> dict[str, str]:
    if not path.is_file():
        fail(f"missing manifest {path}", 2)
    entries = {}
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split()
        if len(parts) != 2 or len(parts[0]) != 64 or any(c not in "0123456789abcdef" for c in parts[0]):
            fail(f"malformed manifest line {line!r}", 2)
        entries[parts[1]] = parts[0]
    return entries


def check_frozen() -> None:
    main_manifest = HOLDOUT / MANIFEST
    test_manifest = TEST_HOLDOUT / MANIFEST
    manifest = read_manifest(main_manifest)
    if set(manifest) != {POS_NAME, NEG_NAME}:
        fail(f"manifest must list exactly {POS_NAME} and {NEG_NAME}: {sorted(manifest)}")
    if not test_manifest.is_file() or test_manifest.read_bytes() != main_manifest.read_bytes():
        fail("test-resource manifest differs or is missing")
    for name, expected in manifest.items():
        main_file = HOLDOUT / name
        test_file = TEST_HOLDOUT / name
        if not main_file.is_file():
            fail(f"missing {main_file.relative_to(ROOT)}", 2)
        if not test_file.is_file():
            fail(f"missing {test_file.relative_to(ROOT)}", 2)
        if sha256(main_file) != expected:
            fail(f"SHA-256 drift for {name}: expected {expected}, got {sha256(main_file)}")
        if test_file.read_bytes() != main_file.read_bytes():
            fail(f"test-resource mirror differs for {name}")


def check_positives(helpers) -> list[dict]:
    entries = helpers.load_entries(HOLDOUT / POS_NAME)
    if len(entries) < MIN_QUESTIONS:
        fail(f"second holdout has {len(entries)} questions, expected >= {MIN_QUESTIONS}")
    ids, texts, categories, products = set(), set(), Counter(), Counter()
    for index, q in enumerate(entries, 1):
        unknown = set(q) - QUESTION_KEYS
        if unknown:
            fail(f"question {index} has unknown keys {sorted(unknown)}")
        for required in ("id", "question", "category", "source", "product",
                         "heading_contains", "must_contain_terms"):
            if required not in q or q[required] in (None, ""):
                fail(f"question {index} missing {required}")
        has_ext = isinstance(q.get("external_id"), str) and q["external_id"].strip()
        has_re = isinstance(q.get("title_regex"), str) and q["title_regex"].strip()
        if bool(has_ext) == bool(has_re):
            fail(f"question {q['id']} must have exactly one target locator")
        if q["category"] not in CATEGORIES:
            fail(f"question {q['id']} invalid category {q['category']!r}")
        if q["product"] not in PRODUCTS:
            fail(f"question {q['id']} invalid product {q['product']!r}")
        terms = q["must_contain_terms"]
        if not isinstance(terms, list) or not terms or any(
                not isinstance(t, str) or not t.strip() for t in terms):
            fail(f"question {q['id']} has invalid must_contain_terms")
        if q["category"] != "de-paraphrase" and not q["question"].strip().endswith("?"):
            fail(f"question {q['id']} is not phrased as a question")
        if q["id"] in ids:
            fail(f"duplicate id {q['id']}")
        ids.add(q["id"])
        nt = helpers.normalize(q["question"])
        if nt in texts:
            fail(f"duplicate normalized question text for {q['id']}")
        texts.add(nt)
        categories[q["category"]] += 1
        products[q["product"]] += 1
    print(f"holdout second: {len(entries)} unique questions; categories={dict(categories)}; "
          f"products={dict(sorted(products.items()))}")
    return entries


def check_leakage(helpers, positives: list[dict]) -> None:
    new_ids = {q["id"].strip() for q in positives}
    new_texts = {helpers.normalize(q["question"]) for q in positives}
    other_ids, other_texts = set(), set()
    files = 0
    for root in (MAIN, TEST):
        for path in sorted(root.rglob("*.yaml")):
            rel = path.relative_to(root)
            if rel.name in (POS_NAME, NEG_NAME):
                continue
            if rel.name == "answerability-negatives.yaml" or rel.name.startswith("answerability-negatives-"):
                continue
            files += 1
            for q in helpers.load_entries(path):
                qid = q.get("id")
                if isinstance(qid, str) and qid.strip():
                    other_ids.add(qid.strip())
                text = q.get("question")
                if isinstance(text, str) and text.strip():
                    other_texts.add(helpers.normalize(text))
    id_overlap = sorted(new_ids & other_ids)
    text_overlap = sorted(new_texts & other_texts)
    if id_overlap:
        fail(f"{len(id_overlap)} second-holdout ids overlap other sets: {id_overlap[:5]}")
    if text_overlap:
        fail(f"{len(text_overlap)} second-holdout questions overlap other sets: {text_overlap[:3]}")
    print(f"holdout second: 0 id/text overlap against {len(other_ids)} ids in {files} other "
          f"eval files (including frozen holdouts)")


def check_negatives(helpers, positives: list[dict]) -> None:
    raw = HOLDOUT / NEG_NAME
    text = raw.read_text(encoding="utf-8")
    entries = []
    current = None
    in_terms = False
    for line in text.splitlines():
        m = __import__("re").match(r"^- ([A-Za-z_]+):\s*(.*)$", line)
        if m:
            key, val = m.group(1), m.group(2)
            if key == "id":
                current = {}
                entries.append(current)
            if current is not None:
                current[key] = helpers.unquote_scalar(val) if val.startswith(("'", '"')) else val
            in_terms = False
            continue
        m2 = __import__("re").match(r"^  ([A-Za-z_]+):\s*(.*)$", line)
        if m2 and current is not None:
            key, val = m2.group(1), m2.group(2)
            if key == "anchor_terms":
                if val.strip().startswith("["):
                    import json as _json
                    try:
                        current[key] = _json.loads(val.strip())
                    except ValueError:
                        current[key] = []
                    in_terms = False
                else:
                    current[key] = []
                    in_terms = True
            elif key == "why":
                current[key] = val.strip()
                in_terms = False
            else:
                current[key] = helpers.unquote_scalar(val)
                in_terms = False
            continue
        m3 = __import__("re").match(r"^  - (.+)$", line)
        if m3 and current is not None and in_terms:
            current.setdefault("anchor_terms", []).append(helpers.unquote_scalar(m3.group(1)))
    if len(entries) < MIN_PROBES:
        fail(f"second negative probes: {len(entries)} probes, expected >= {MIN_PROBES}")
    ids, questions = set(), set()
    pos_texts = {helpers.normalize(q["question"]) for q in positives}
    existing_ids, existing_q = set(), set()
    for path in (MAIN / "answerability-negatives.yaml", TEST / "answerability-negatives.yaml"):
        for raw_line in path.read_text(encoding="utf-8").splitlines():
            import re
            mi = re.match(r"^\s*- id:\s*(\S+)", raw_line)
            if mi:
                existing_ids.add(mi.group(1).strip("'\""))
    for p in entries:
        for key in ("id", "question", "kind", "anchor_terms"):
            if key not in p or not p[key]:
                fail(f"negative probe missing {key}: {p!r}")
        if p["kind"] not in PROBE_KINDS:
            fail(f"negative probe {p.get('id')} invalid kind {p.get('kind')!r}")
        unknown = set(p) - PROBE_KEYS
        if unknown:
            fail(f"negative probe {p.get('id')} unknown keys {sorted(unknown)}")
        if p["id"] in ids or p["id"] in existing_ids:
            fail(f"duplicate negative probe id {p['id']}")
        ids.add(p["id"])
        nq = helpers.normalize(p["question"])
        if nq in questions or nq in pos_texts or nq in existing_q:
            fail(f"negative probe question overlaps: {p['id']}")
        questions.add(nq)
    print(f"holdout second: {len(entries)} companion negative probes "
          f"({dict(Counter(p['kind'] for p in entries))})")


def main() -> None:
    helpers = _load_parse_helpers()
    check_frozen()
    positives = check_positives(helpers)
    check_leakage(helpers, positives)
    check_negatives(helpers, positives)
    print("holdout second OK")


if __name__ == "__main__":
    main()
