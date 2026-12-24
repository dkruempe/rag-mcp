#!/usr/bin/env python3
"""Generate the second independent frozen holdout from selected sections.

Reads /tmp/opencode/selected_sections.json and /tmp/opencode/selected_text.tsv,
writes the YAML question set, negative probe companion and manifests to the
main and test resource mirrors, and prints a summary.
"""
import csv
import glob
import hashlib
import json
import os
import re
import sys
import unicodedata
from collections import Counter, defaultdict

import yaml

ROOT = "/home/dominik/rag-mcp"
SEED = "second-holdout-2026-12-24"
MAIN_HOLDOUT = os.path.join(ROOT, "src/main/resources/eval/holdout")
TEST_HOLDOUT = os.path.join(ROOT, "src/test/resources/eval/holdout")
POS_NAME = "questions-holdout-second.yaml"
NEG_NAME = "answerability-negatives-second.yaml"
MANIFEST = "holdout-second.sha256"

GERUND = {
    "configuring": "configure", "creating": "create", "using": "use", "enabling": "enable",
    "disabling": "disable", "setting": "set", "adding": "add", "installing": "install",
    "running": "run", "building": "build", "writing": "write", "reading": "read",
    "managing": "manage", "monitoring": "monitor", "deploying": "deploy", "testing": "test",
    "debugging": "debug", "tuning": "tune", "securing": "secure", "migrating": "migrate",
    "upgrading": "upgrade", "handling": "handle", "defining": "define", "passing": "pass",
    "calling": "call", "starting": "start", "stopping": "stop", "logging": "log",
    "loading": "load", "exporting": "export", "importing": "import", "publishing": "publish",
    "scheduling": "schedule", "caching": "cache", "routing": "route", "filtering": "filter",
    "validating": "validate", "customizing": "customize", "accessing": "access",
    "connecting": "connect", "querying": "query", "choosing": "choose", "selecting": "select",
    "comparing": "compare", "combining": "combine", "splitting": "split", "generating": "generate",
    "documenting": "document", "reviewing": "review", "inspecting": "inspect",
    "understanding": "understand", "controlling": "control", "driving": "drive",
    "registering": "register", "initializing": "initialize", "implementing": "implement",
    "extending": "extend", "overriding": "override", "injecting": "inject", "mapping": "map",
    "binding": "bind", "parsing": "parse", "formatting": "format", "converting": "convert",
    "storing": "store", "persisting": "persist", "indexing": "index", "searching": "search",
    "retrieving": "retrieve", "updating": "update", "deleting": "delete", "removing": "remove",
    "inserting": "insert", "sorting": "sort", "grouping": "group", "joining": "join",
    "merging": "merge", "copying": "copy", "moving": "move", "sharing": "share",
    "authenticating": "authenticate", "authorizing": "authorize", "encrypting": "encrypt",
    "decrypting": "decrypt", "signing": "sign", "verifying": "verify", "rotating": "rotate",
    "refreshing": "refresh", "reloading": "reload", "restarting": "restart", "resetting": "reset",
    "specifying": "specify", "describing": "describe", "recording": "record", "reporting": "report",
    "testing": "test", "publishing": "publish", "subscribing": "subscribe",
    "consuming": "consume", "producing": "produce", "sending": "send", "receiving": "receive",
    "exposing": "expose", "discovering": "discover", "working": "work", "getting": "get",
    "making": "make", "keeping": "keep", "subscribing": "subscribe", "providing": "provide",
    "requiring": "require", "allowing": "allow", "supporting": "support", "rejecting": "reject",
    "accepting": "accept", "measuring": "measure", "profiling": "profile",
    "benchmarking": "benchmark", "certifying": "certify", "scheduling": "schedule",
}

IMPERATIVE = {
    "configure", "create", "use", "enable", "disable", "set", "add", "install", "run",
    "build", "write", "read", "manage", "monitor", "deploy", "test", "debug", "tune",
    "secure", "migrate", "upgrade", "handle", "define", "pass", "call", "start", "stop",
    "log", "load", "export", "import", "publish", "schedule", "cache", "route", "filter",
    "validate", "customize", "access", "connect", "query", "choose", "select", "compare",
    "combine", "split", "generate", "document", "review", "inspect", "understand", "control",
    "drive", "register", "initialize", "implement", "extend", "override", "inject", "map",
    "bind", "parse", "format", "convert", "store", "persist", "index", "search", "retrieve",
    "update", "delete", "remove", "insert", "sort", "group", "join", "merge", "copy", "move",
    "share", "authenticate", "authorize", "encrypt", "decrypt", "sign", "verify", "rotate",
    "refresh", "reload", "restart", "reset", "specify", "describe", "record", "report",
    "subscribe", "consume", "produce", "send", "receive", "expose", "discover",
}

QUESTION_STARTERS = re.compile(
    r"^(how|what|why|when|where|which|who|can|is|are|does|do|should|will|could|would)\b", re.I)

NUMBERING = [
    re.compile(r"^\d+(?:\.\d+)*\.?\s+"),
    re.compile(r"^[A-Z]\.\d+(?:\.\d+)*\.?\s+"),
    re.compile(r"^(?:Chapter|Part|Appendix|Section|Step)\s+[\w.+-]+\.?\s+", re.I),
    re.compile(r"^[IVXLC]+\.\s+"),
]

STOP = set("""
the and for are but not you all any can had her was one our out day get has him his how its may new now old see
two way who did got let put say she too use with that this from they will have been more when what which their
there than then them these only also into other some such only over under about after before between during
without through because while where when with within would could should must does is are was were be been being
has have had do does did done make makes made using used uses user users one two three first second next last
same different other others etc example examples note notes page pages section sections chapter chapters see also
following follow included include includes including allows allow allowed provides provide provided requires require
required support supports supported default defaults value values option options type types file files list lists
information overview contents content documentation guide reference manual reference references details detail
""".split())

TOKEN_RE = re.compile(r"[A-Za-z][A-Za-z0-9_.-]{3,}")


def norm(s):
    return re.sub(r"\s+", " ", unicodedata.normalize("NFKC", s or "").lower()).strip()


def strip_numbering(leaf):
    out = leaf.strip()
    changed = True
    while changed:
        changed = False
        for rx in NUMBERING:
            m = rx.match(out)
            if m and m.end() < len(out):
                out = out[m.end():].strip()
                changed = True
    return out or leaf.strip()


def lower_first(s):
    if not s:
        return s
    return s[0].lower() + s[1:]


def verb_phrase(display):
    """Return the verb phrase if display starts with a verb/gerund, else None."""
    words = display.split()
    if not words:
        return None
    first = words[0].strip(".:").lower()
    rest = " ".join(words[1:])
    if rest and rest.split()[0].lower() in {"up", "out", "down", "off", "on"}:
        rw = rest.split()
        rw[0] = rw[0].lower()
        rest = " ".join(rw)
    if first in GERUND:
        return (GERUND[first] + (" " + rest if rest else "")).strip(), None
    if first in IMPERATIVE:
        return (first + (" " + rest if rest else "")).strip(), None
    return None


def action_question(display, product_label):
    if display.lower().startswith("how to "):
        return f"How do I {display[7:].strip().rstrip('?')} in {product_label}?"
    if QUESTION_STARTERS.match(display):
        return f"{display.rstrip('?').strip()} in {product_label}?"
    phrase = verb_phrase(display)
    if phrase is not None:
        verb_phrase_text = phrase[0]
        return f"How do I {verb_phrase_text} in {product_label}?"
    return f"What should I know about {display} in {product_label}?"


def make_question(category, leaf, product_label, product, idx):
    display = strip_numbering(leaf).strip().rstrip(".: ")
    if not display:
        display = leaf
    if category == "de-paraphrase":
        templates = [
            f"Wie funktioniert {display} in {product_label}?",
            f"Was sollte ich über {display} in {product_label} wissen?",
            f"Wo finde ich Informationen über {display} in {product_label}?",
        ]
        return templates[idx % len(templates)]
    if category == "error":
        if QUESTION_STARTERS.match(display) or display.lower().startswith("how to "):
            return action_question(display, product_label)
        phrase = verb_phrase(display)
        if phrase is not None:
            return f"How do I {phrase[0]} in {product_label}?"
        return f"How do I handle {lower_first(display)} in {product_label}?"
    if category == "heading":
        return f"Where is {display} documented in {product_label}?"
    if category == "multi-page":
        return f"What does the {display} section cover in {product_label}?"
    if category == "table":
        return f"What options are listed under {display} in {product_label}?"
    if category == "code":
        return f"What code example is given for {display} in {product_label}?"
    # identifier and en-natural
    return action_question(display, product_label)


def pick_terms(texts):
    """Pick 2 distinctive terms that survive HitMatcher.containsAllTerms."""
    joined = "\n".join(texts)
    if not joined.strip():
        return []
    norm_joined = norm(joined)
    token_lists = []
    for t in texts:
        token_lists.append(set(m.group(0) for m in TOKEN_RE.finditer(t)))
    common = set.intersection(*token_lists) if token_lists else set()
    counts = Counter(m.group(0) for m in TOKEN_RE.finditer(joined))
    stop_l = {w.lower() for w in STOP}

    def score(w):
        lw = w.lower()
        tech = 0
        if re.search(r"[a-z][A-Z]", w) or re.search(r"[A-Z]{2,}", w):
            tech += 3
        if any(ch.isdigit() for ch in w):
            tech += 2
        if any(ch in w for ch in "._-"):
            tech += 2
        if len(w) >= 6:
            tech += 1
        return (w in common, tech, -counts[w], -len(w),

                hashlib.sha256((SEED + ":" + w).encode()).hexdigest())

    candidates = []
    for w in counts:
        if len(w) < 3 or len(w) > 40:
            continue
        if w.lower() in stop_l:
            continue
        if re.fullmatch(r"[\d._-]+", w):
            continue
        # must survive normalized substring check
        if norm(w) not in norm_joined:
            continue
        candidates.append(w)
    if not candidates:
        return []
    candidates.sort(key=score, reverse=True)
    picked = []
    for w in candidates:
        if any(norm(w) in norm(p) or norm(p) in norm(w) for p in picked):
            continue
        picked.append(w)
        if len(picked) == 2:
            break
    return picked


def main():
    selected = json.load(open("/tmp/opencode/selected_sections.json"))
    texts = defaultdict(list)
    for line in open("/tmp/opencode/selected_text.tsv", encoding="utf-8"):
        parts = line.rstrip("\n").split("\t", 2)
        if len(parts) < 3:
            continue
        texts[parts[0]].append(parts[2])

    existing_ids, existing_texts, existing_neg_ids, existing_neg_q = set(), set(), set(), set()
    for f in sorted(glob.glob(os.path.join(ROOT, "src/main/resources/eval/**/*.yaml"), recursive=True)):
        if os.path.basename(f) in (POS_NAME, NEG_NAME):
            continue
        try:
            doc = yaml.safe_load(open(f, encoding="utf-8")) or {}
        except Exception:
            continue
        if isinstance(doc, dict) and doc.get("questions"):
            for q in doc["questions"]:
                if isinstance(q, dict):
                    existing_ids.add(q.get("id"))
                    existing_texts.add(norm(q.get("question")))
        if isinstance(doc, dict) and doc.get("probes"):
            for p in doc["probes"]:
                if isinstance(p, dict):
                    existing_neg_ids.add(p.get("id"))
                    existing_neg_q.add(norm(p.get("question")))
    # also compare to test mirror sets
    for f in sorted(glob.glob(os.path.join(ROOT, "src/test/resources/eval/**/*.yaml"), recursive=True)):
        if os.path.basename(f) in (POS_NAME, NEG_NAME):
            continue
        try:
            doc = yaml.safe_load(open(f, encoding="utf-8")) or {}
        except Exception:
            continue
        if isinstance(doc, dict) and doc.get("questions"):
            for q in doc["questions"]:
                if isinstance(q, dict):
                    existing_ids.add(q.get("id"))
                    existing_texts.add(norm(q.get("question")))

    out = []
    seen_ids, seen_texts = set(), set()
    dropped = []
    by_prod = Counter()
    for idx, c in enumerate(selected):
        row = c["row"]
        leaf = c["leaf"]
        product = c["product"]
        plabel = c["product_label"]
        category = c["category"]
        sid = str(row["SECTION_ID"])
        section_texts = texts.get(sid, [])
        terms = pick_terms(section_texts)
        if len(terms) < 2:
            dropped.append((sid, leaf, "terms:" + str(terms)))
            continue
        question = make_question(category, leaf, plabel, product, idx)
        if not question.endswith("?"):
            question = question.rstrip(".") + "?"
        # normalize whitespace
        question = re.sub(r"\s+", " ", question).strip()
        if norm(question) in existing_texts or norm(question) in seen_texts:
            dropped.append((sid, leaf, "duplicate-question"))
            continue
        qid = "holdout-second-" + hashlib.sha256(
            (SEED + ":" + product + ":" + row["SOURCE"] + ":" + row["EXTERNAL_ID"] + ":" + leaf).encode()
        ).hexdigest()[:10]
        if qid in existing_ids or qid in seen_ids:
            dropped.append((sid, leaf, "duplicate-id"))
            continue
        seen_ids.add(qid)
        seen_texts.add(norm(question))
        out.append({
            "id": qid,
            "question": question,
            "category": category,
            "source": row["SOURCE"],
            "product": product,
            "external_id": row["EXTERNAL_ID"],
            "heading_contains": leaf,
            "must_contain_terms": terms,
        })
        by_prod[product] += 1

    if dropped:
        print("DROPPED:", dropped, file=sys.stderr)
    print(f"generated {len(out)} questions", file=sys.stderr)
    print("by product:", dict(sorted(by_prod.items())), file=sys.stderr)
    print("by category:", dict(Counter(q["category"] for q in out)), file=sys.stderr)

    header = (
        "# Second independent frozen holdout (2026-12-24).\n"
        "# Generated deterministically from the live index (corpus content SHA\n"
        "# a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a, 6,243 docs /\n"
        "# 97,313 chunks) with seed \"second-holdout-2026-12-24\".\n"
        "# Targets are heading-disjoint against all pre-existing eval sets and the\n"
        "# 160-question holdout. Do not edit by hand; schema matches the other holdouts.\n"
        "version: 1\nquestions:\n"
    )
    body = yaml.safe_dump(out, sort_keys=False, allow_unicode=True, default_flow_style=False,
                          width=1000)
    os.makedirs(MAIN_HOLDOUT, exist_ok=True)
    os.makedirs(TEST_HOLDOUT, exist_ok=True)
    pos_text = header + body
    open(os.path.join(MAIN_HOLDOUT, POS_NAME), "w", encoding="utf-8").write(pos_text)
    open(os.path.join(TEST_HOLDOUT, POS_NAME), "w", encoding="utf-8").write(pos_text)

    # ---- companion negative probes (unanswerable + ambiguous) ----
    probes = build_negative_probes(existing_neg_ids, existing_neg_q)
    neg_header = (
        "# Second companion negative probes (2026-12-24): unanswerable and ambiguous\n"
        "# questions for the answerability gate, paired with the second holdout.\n"
        "# All ids and texts are disjoint from answerability-negatives.yaml.\n"
        "version: 1\nprobes:\n"
    )
    neg_text = neg_header + yaml.safe_dump(probes, sort_keys=False, allow_unicode=True,
                                           default_flow_style=False, width=1000)
    open(os.path.join(MAIN_HOLDOUT, NEG_NAME), "w", encoding="utf-8").write(neg_text)
    open(os.path.join(TEST_HOLDOUT, NEG_NAME), "w", encoding="utf-8").write(neg_text)

    # manifest
    def sha(path):
        return hashlib.sha256(open(path, "rb").read()).hexdigest()

    lines = [
        f"{sha(os.path.join(MAIN_HOLDOUT, POS_NAME))}  {POS_NAME}",
        f"{sha(os.path.join(MAIN_HOLDOUT, NEG_NAME))}  {NEG_NAME}",
    ]
    manifest_text = "\n".join(lines) + "\n"
    open(os.path.join(MAIN_HOLDOUT, MANIFEST), "w", encoding="utf-8").write(manifest_text)
    open(os.path.join(TEST_HOLDOUT, MANIFEST), "w", encoding="utf-8").write(manifest_text)
    print("manifest:\n" + manifest_text, file=sys.stderr)


def build_negative_probes(existing_ids, existing_texts):
    """30 unanswerable/ambiguous probes with ids disjoint from the existing set."""
    raw = [
        # off-corpus (unanswerable from this corpus): kind off-corpus
        ("off-corpus", "en", None, "How do I query a ServiceNow GlideRecord in a client script?", ["GlideRecord"]),
        ("off-corpus", "en", None, "How do I recycle an IIS application pool with appcmd?", ["appcmd"]),
        ("off-corpus", "en", None, "How do I enable PowerShell remoting with WinRM?", ["WinRM"]),
        ("off-corpus", "en", None, "How do I create a SharePoint document library with REST?", ["SharePoint"]),
        ("off-corpus", "en", None, "How do I define an Eloquent relationship in Laravel?", ["Laravel"]),
        ("off-corpus", "en", None, "How do I configure a Django model field for JSON?", ["Django"]),
        ("off-corpus", "en", None, "How do I wire a Symfony service container?", ["Symfony"]),
        ("off-corpus", "en", None, "How do I use Jetpack Compose state hoisting?", ["Jetpack"]),
        ("off-corpus", "en", None, "How do I validate a FastAPI request body with Pydantic?", ["FastAPI"]),
        ("off-corpus", "en", None, "How do I run a VBScript with CScript?", ["VBScript"]),
        # near-miss: vocabulary exists but the specific entity/option does not
        ("near-miss", "en", None, "How do I configure spring.datasource.oracle.ucp.max-pool-size in Spring Boot?", ["spring.datasource.oracle", "oracle.ucp.jdbc"]),
        ("near-miss", "en", None, "What does the Maven property maven.compiler.releaseExact do?", ["maven.compiler.releaseExact"]),
        ("near-miss", "en", None, "How does the Gradle task validatePluginsStrict handle binary compatibility?", ["validatePluginsStrict"]),
        ("near-miss", "en", None, "Which CICS command code EXEC CICS SPLITTRANSACTION uses?", ["SPLITTRANSACTION"]),
        ("near-miss", "en", None, "What does the DB2 configuration parameter applheapsz_max_lock escalate do?", ["applheapsz_max_lock"]),
        ("near-miss", "en", None, "How do I enable the Kubernetes feature gate PodLifecycleSleepActionAllowlist?", ["PodLifecycleSleepActionAllowlist"]),
        ("near-miss", "en", None, "What does the Docker Compose key services.build.remote.progress_force do?", ["progress_force"]),
        ("near-miss", "en", None, "How does the JUnit annotation @AggregateWith display results?", ["@AggregateWithTimeout"]),
        ("near-miss", "en", None, "What does the TypeScript compiler flag noUncheckedIndexAccess enforce?", ["noUncheckedIndexAccess"]),
        ("near-miss", "en", None, "How do I use the Home Assistant service climate.set_temperature_floor?", ["climate.set_temperature_floor"]),
        # ambiguous: several products plausible, no single evidence set wins
        ("ambiguous", "en", None, "How do I configure connection pool size and timeout?", ["pool", "timeout"]),
        ("ambiguous", "en", None, "How do I enable debug logging for transactions?", ["debug", "transaction"]),
        ("ambiguous", "en", None, "How do I secure a REST API with role-based access control?", ["security", "role"]),
        ("ambiguous", "en", None, "How do I change the default port of the server?", ["port", "server"]),
        ("ambiguous", "en", None, "How do I back up and restore a database?", ["backup", "restore"]),
        ("ambiguous", "en", None, "How do I configure a message queue consumer?", ["queue", "consumer"]),
        ("ambiguous", "de", None, "Wie konfiguriere ich die Datenbankverbindung für Anwendungen?", ["database", "connection"]),
        ("ambiguous", "en", None, "How do I tune garbage collection memory settings?", ["memory", "garbage collection"]),
        ("ambiguous", "en", None, "How do I manage environment-specific configuration variables?", ["environment", "configuration"]),
        ("ambiguous", "en", None, "How do I enable TLS encryption for the listener?", ["TLS", "encryption"]),
    ]
    out = []
    seen_q = set()
    for i, (kind, lang, product, q, anchors) in enumerate(raw, 1):
        assert norm(q) not in seen_q and norm(q) not in existing_texts, q
        seen_q.add(norm(q))
        pid = f"holdout2-neg-{i:02d}"
        assert pid not in existing_ids
        out.append({
            "id": pid,
            "question": q,
            "kind": kind,
            "lang": lang,
            "anchor_terms": anchors,
            "why": "second holdout companion probe",
        })
    return out


if __name__ == "__main__":
    main()
