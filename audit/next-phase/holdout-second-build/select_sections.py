#!/usr/bin/env python3
"""Select section-disjoint candidate sections for the second independent holdout.

Reads /tmp/opencode/sections2.tsv, /tmp/opencode/section_chunks.tsv and all
existing eval YAML, prints the selected sections as JSON to stdout.
"""
import collections
import csv
import glob
import hashlib
import json
import os
import re
import sys
import unicodedata

try:
    import yaml
except ImportError:
    sys.exit("PyYAML required")

ROOT = "/home/dominik/rag-mcp"
SEED = "second-holdout-2026-12-24"

# product -> (quota, {category: count}, number of identifier slots in remainder)
PLAN = {
    "spring-boot":   dict(quota=30, specials={"de-paraphrase": 3, "error": 1, "table": 1, "heading": 1, "multi-page": 2}, ident=10),
    "spring-batch":  dict(quota=20, specials={"de-paraphrase": 2, "heading": 1, "multi-page": 1}, ident=8),
    "postgresql":    dict(quota=25, specials={"de-paraphrase": 2, "error": 1, "table": 1, "code": 1, "heading": 1, "multi-page": 2}, ident=8),
    "docker":        dict(quota=15, specials={"de-paraphrase": 1, "error": 1, "code": 1, "heading": 1, "multi-page": 1}, ident=5),
    "kubernetes":    dict(quota=15, specials={"de-paraphrase": 1, "heading": 1, "multi-page": 1}, ident=6),
    "maven":         dict(quota=12, specials={"de-paraphrase": 1, "table": 1, "code": 1, "heading": 1}, ident=4),
    "gradle":        dict(quota=12, specials={"de-paraphrase": 1, "error": 2, "table": 1, "code": 1, "heading": 1}, ident=3),
    "junit":         dict(quota=10, specials={"de-paraphrase": 1, "table": 1, "code": 1}, ident=3),
    "typescript":    dict(quota=10, specials={"de-paraphrase": 1}, ident=4),
    "home-assistant": dict(quota=15, specials={"de-paraphrase": 1, "error": 1, "code": 1, "heading": 1, "multi-page": 1}, ident=5),
    "clean-code":    dict(quota=5, specials={}, ident=2),
    "db2-luw":       dict(quota=15, specials={"de-paraphrase": 1, "error": 2, "table": 1, "code": 1, "multi-page": 1}, ident=4),
    "zos":           dict(quota=11, specials={"de-paraphrase": 1, "error": 1, "table": 1, "heading": 1, "multi-page": 1}, ident=3),
    "db2-zos":       dict(quota=8, specials={"de-paraphrase": 1, "error": 1}, ident=3),
    "cics":          dict(quota=11, specials={"de-paraphrase": 1, "error": 1, "table": 1, "code": 1, "multi-page": 1}, ident=3),
    "cobol":         dict(quota=9, specials={"de-paraphrase": 1, "error": 1, "table": 1, "code": 1, "multi-page": 1}, ident=2),
    "hlasm":         dict(quota=5, specials={"de-paraphrase": 1, "table": 1, "code": 1, "heading": 1}, ident=0),
}

PRODUCT_LABEL = {
    "spring-boot": "Spring Boot", "spring-batch": "Spring Batch", "postgresql": "PostgreSQL",
    "docker": "Docker", "kubernetes": "Kubernetes", "maven": "Maven", "gradle": "Gradle",
    "junit": "JUnit", "typescript": "TypeScript", "home-assistant": "Home Assistant",
    "clean-code": "Clean Code", "db2-luw": "Db2 for LUW", "zos": "z/OS",
    "db2-zos": "Db2 for z/OS", "cics": "CICS", "cobol": "COBOL", "hlasm": "HLASM",
}

JUNK = re.compile(
    r"(page \d+|table of contents|^contents$|^index$|^glossary$|bibliography|^foreword$|"
    r"^preface$|copyright|acknowledg|contributors|^untitled$|legal|license|trademark|"
    r"^notices$|accessibility|submit correction|was this|edit this|send feedback|"
    r"report an issue|^about this|^example:|^yaml example|^figure \d|^table \d|^toc$|"
    r"^home-assistant\.io$|^en$|^edit source|^improve this page|^quick links|"
    r"^see also$|^related pages|^next up$|^previous$|^back to top|^skip to)", re.I)

NOUN_QUESTION_STARTERS = re.compile(
    r"^(how|what|why|when|where|which|who|can|is|are|does|do|should|will)\b", re.I)


def norm(s):
    return re.sub(r"\s+", " ", unicodedata.normalize("NFKC", s or "").lower()).strip()


def normpath(v):
    v = (v or "").replace("\\", "/").strip()
    while v.startswith("./"):
        v = v[2:]
    while v.startswith("/"):
        v = v[1:]
    return v


def leaf_of(row):
    return row["HEADING_PATH"].split(" > ")[-1].strip()


def clean_leaf(raw):
    leaf = raw.strip()
    leaf = re.sub(r"\s+#+\s*$", "", leaf).strip()
    leaf = re.sub(r"\s*#+\s*$", "", leaf).strip() if leaf.count("#") == 1 and not leaf.lstrip().startswith("#") else leaf
    leaf = re.sub(r"\s+$", "", leaf)
    return leaf


def good_leaf(leaf, raw_path):
    if len(leaf) < 8 or len(leaf) > 90:
        return False
    if not re.search(r"[A-Za-z]{3}", leaf):
        return False
    if JUNK.search(leaf):
        return False
    if re.fullmatch(r"[\d.\s]+", leaf):
        return False
    if re.search(r"\b(page|seite) \d+\b", leaf, re.I):
        return False
    if re.match(r"^Package\s", strip_num(leaf)):
        return False
    if leaf not in raw_path:
        return False
    return True


def techtok(leaf):
    return bool(re.search(
        r"[A-Z][a-z]+[A-Z]|[a-z]+[A-Z][A-Za-z]*|[A-Z]{3,}[A-Z0-9_-]*|@\w+|--[\w-]+|"
        r"\b\w+\(\)|\b\w+\.\w+|_[a-z]+\b", leaf))


def error_like(leaf):
    return bool(re.search(
        r"error|fail|exception|troubleshoot|problem|warning|diagnos|debug|crash|denied|"
        r"timeout|issue|fault|invalid|reject|refus", leaf, re.I))


def strip_num(leaf):
    out = leaf.strip()
    pats = [r"^\d+(?:\.\d+)*\.?\s+", r"^[A-Z]\.\d+(?:\.\d+)*\.?\s+",
            r"^(?:Chapter|Part|Appendix|Section|Step)\s+[\w.+-]+\.?\s+", r"^[IVXLC]+\.\s+"]
    changed = True
    while changed:
        changed = False
        for pat in pats:
            m = re.match(pat, out, re.I)
            if m and m.end() < len(out):
                out = out[m.end():].strip()
                changed = True
    return out or leaf.strip()


def verb_like(leaf):
    first = strip_num(leaf).split()[0].strip(".:").lower() if strip_num(leaf).split() else ""
    verbs = {
        "configuring", "creating", "using", "enabling", "disabling", "setting", "adding",
        "installing", "running", "building", "writing", "reading", "managing", "monitoring",
        "deploying", "testing", "debugging", "tuning", "securing", "migrating", "upgrading",
        "handling", "defining", "passing", "calling", "starting", "stopping", "logging",
        "loading", "exporting", "importing", "publishing", "scheduling", "caching", "routing",
        "filtering", "validating", "customizing", "accessing", "connecting", "querying",
        "choosing", "selecting", "comparing", "combining", "splitting", "generating",
        "documenting", "reviewing", "inspecting", "understanding", "controlling", "driving",
        "registering", "initializing", "implementing", "extending", "overriding", "injecting",
        "mapping", "binding", "parsing", "formatting", "converting", "storing", "persisting",
        "indexing", "searching", "retrieving", "updating", "deleting", "removing", "inserting",
        "sorting", "grouping", "joining", "merging", "copying", "moving", "sharing",
        "authenticating", "authorizing", "encrypting", "decrypting", "signing", "verifying",
        "rotating", "refreshing", "reloading", "restarting", "resetting",
        "configure", "create", "use", "enable", "disable", "set", "add", "install", "run",
        "build", "write", "read", "manage", "monitor", "deploy", "test", "debug", "tune",
        "secure", "migrate", "upgrade", "handle", "define", "pass", "call", "start", "stop",
        "log", "load", "export", "import", "publish", "schedule", "cache", "route", "filter",
        "validate", "customize", "access", "connect", "query", "choose", "select", "compare",
        "combine", "split", "generate", "document", "review", "inspect", "understand",
        "control", "drive", "register", "initialize", "implement", "extend", "override",
        "inject", "map", "bind", "parse", "format", "convert", "store", "persist", "index",
        "search", "retrieve", "update", "delete", "remove", "insert", "sort", "group", "join",
        "merge", "copy", "move", "share", "authenticate", "authorize", "encrypt", "decrypt",
        "sign", "verify", "rotate", "refresh", "reload", "restart", "reset",
    }
    if first in verbs:
        return True
    return bool(re.match(r"^(how|what|why|when|where|which|who|can|is|are|does|do|should|will)\b", strip_num(leaf), re.I))


def load_used():
    used_ids, used_texts = set(), set()
    used_heads = collections.defaultdict(set)
    used_doc_regex = collections.defaultdict(list)
    for f in sorted(glob.glob(os.path.join(ROOT, "src/main/resources/eval/**/*.yaml"), recursive=True)):
        if f.endswith("answerability-negatives.yaml"):
            continue
        # Only existing files matter; skip generated second-holdout if present.
        if "questions-holdout-second" in f:
            continue
        try:
            doc = yaml.safe_load(open(f, encoding="utf-8")) or {}
        except Exception:
            continue
        for q in doc.get("questions") or []:
            if not isinstance(q, dict):
                continue
            used_ids.add(q.get("id"))
            used_texts.add(norm(q.get("question")))
            src = q.get("source")
            if q.get("external_id"):
                key = (src, normpath(q["external_id"]))
                if q.get("heading_contains"):
                    used_heads[key].add(norm(q["heading_contains"]))
            elif q.get("title_regex"):
                used_doc_regex[src].append(re.compile(q["title_regex"], re.I))
    return used_ids, used_texts, used_heads, used_doc_regex


def main():
    rows = list(csv.DictReader(open("/tmp/opencode/sections2.tsv"), delimiter="\t"))
    chunkinfo = {r["SECTION_ID"]: r for r in csv.DictReader(open("/tmp/opencode/section_chunks.tsv"), delimiter="\t")}
    children = collections.Counter()
    for r in rows:
        if r["PARENT_ID"]:
            children[r["PARENT_ID"]] += 1

    used_ids, used_texts, used_heads, used_doc_regex = load_used()

    # Resolve used headings onto stored document keys (suffix match like EvalTargetResolver).
    docs_by_source = collections.defaultdict(set)
    for r in rows:
        docs_by_source[r["SOURCE"]].add(r["EXTERNAL_ID"])

    used_heads_stored = collections.defaultdict(set)
    used_docs = set()
    for (src, ext), hs in used_heads.items():
        matches = [e for e in docs_by_source.get(src, [])
                   if normpath(e) == ext or normpath(e).endswith("/" + ext)]
        if len(matches) == 1:
            key = (src, matches[0])
            used_docs.add(key)
            used_heads_stored[key].update(hs)
    # regex targets: mark docs used without heading info
    for r in rows:
        for rx in used_doc_regex.get(r["SOURCE"], []):
            if rx.search(r["TITLE"] or ""):
                used_docs.add((r["SOURCE"], r["EXTERNAL_ID"]))
                break

    all_used_headings = {h for hs in used_heads.values() for h in hs if h}

    def collides(row, leaf):
        key = (row["SOURCE"], row["EXTERNAL_ID"])
        nl = norm(leaf)
        if nl in all_used_headings:
            return True
        for uh in used_heads_stored.get(key, ()):  # only headings of same doc
            if not uh:
                continue
            if uh in nl or nl in uh:
                return True
        return False

    by_product = collections.defaultdict(list)
    for r in rows:
        p = r["PRODUCT"]
        if p in PLAN:
            by_product[p].append(r)

    selected = []
    per_doc_used = collections.Counter()

    def hkey(row, leaf):
        return hashlib.sha256((SEED + ":" + row["PRODUCT"] + ":" + row["SOURCE"] + ":"
                               + row["EXTERNAL_ID"] + ":" + leaf).encode()).hexdigest()

    for product, plan in PLAN.items():
        pool = []
        seen_leaf_in_product = set()
        for r in by_product.get(product, []):
            leaf = clean_leaf(leaf_of(r))
            if not good_leaf(leaf, r["HEADING_PATH"]):
                continue
            ci = chunkinfo.get(r["SECTION_ID"], {})
            if int(ci.get("CHUNKS", "0") or 0) < 1:
                continue
            if collides(r, leaf):
                continue
            nl = norm(leaf)
            if nl in seen_leaf_in_product:
                continue
            seen_leaf_in_product.add(nl)
            pool.append({
                "row": r, "leaf": leaf, "hash": hkey(r, leaf),
                "tables": int(ci.get("TABLES", "0") or 0),
                "codes": int(ci.get("CODES", "0") or 0),
                "children": children.get(r["SECTION_ID"], 0),
                "tech": techtok(leaf),
                "error": error_like(leaf),
            })
        pool.sort(key=lambda c: c["hash"])

        quota = plan["quota"]
        doc_count = len({(c["row"]["SOURCE"], c["row"]["EXTERNAL_ID"]) for c in pool})
        DOC_CAP = max(4, -(-quota // max(1, doc_count)))
        chosen = []
        used_here = set()

        def try_take(cat, pred, count):
            got = 0
            for c in pool:
                if got >= count:
                    break
                if c["hash"] in used_here or not pred(c):
                    continue
                doc_key = (c["row"]["SOURCE"], c["row"]["EXTERNAL_ID"])
                if per_doc_used[doc_key] >= DOC_CAP:
                    continue
                used_here.add(c["hash"])
                per_doc_used[doc_key] += 1
                c2 = dict(c)
                c2["category"] = cat
                chosen.append(c2)
                got += 1
            if got < count:
                print(f"WARN {product} {cat}: wanted {count}, got {got}", file=sys.stderr)
            return got

        for cat, cnt in plan["specials"].items():
            if cat == "error":
                try_take(cat, lambda c: c["error"], cnt)
            elif cat == "table":
                try_take(cat, lambda c: c["tables"] > 0 and not c["error"], cnt)
            elif cat == "code":
                try_take(cat, lambda c: c["codes"] > 0, cnt)
            elif cat == "multi-page":
                try_take(cat, lambda c: c["children"] >= 2, cnt)
            elif cat == "heading":
                try_take(cat, lambda c: not c["error"], cnt)
            elif cat == "de-paraphrase":
                try_take(cat, lambda c: not c["error"] and c["children"] == 0
                         and not verb_like(c["leaf"]), cnt)

        remaining = quota - len(chosen)
        ident = min(plan["ident"], remaining)
        try_take("identifier", lambda c: c["tech"], ident)
        remaining = quota - len(chosen)
        try_take("en-natural", lambda c: True, remaining)
        for c in chosen:
            c["product"] = product
            c["product_label"] = PRODUCT_LABEL[product]
        selected.extend(chosen)

    print(f"selected={len(selected)}", file=sys.stderr)
    cat_count = collections.Counter(c["category"] for c in selected)
    print("categories=" + json.dumps(cat_count), file=sys.stderr)
    json.dump(selected, open("/tmp/opencode/selected_sections.json", "w"), indent=1)
    for c in selected[:12]:
        print(f"{c['product']:13s} {c['category']:13s} {c['leaf']!r}", file=sys.stderr)


if __name__ == "__main__":
    main()
