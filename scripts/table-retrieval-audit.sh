#!/usr/bin/env bash
# Table-evidence baseline: run the blind table eval with diagnostics.
#
#   KB_HOME=./data scripts/table-retrieval-audit.sh
#
# The KB home must be stopped (eval takes the single-writer lock). The
# legacy table boost is opt-in; set KB_SEARCH_TABLE_BOOST* explicitly when
# you want the old multiplier in the comparison. Output:
#   target/table-audit/retrieval.md
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HOME_DIR="${KB_HOME:-$ROOT/data}"
JAR="${KB_JAR:-$ROOT/target/kb.jar}"
EVAL_FILE="${KB_EVAL_FILE:-$ROOT/src/test/resources/eval/questions-ibm-table-retrieval.yaml}"
OUT="${KB_TABLE_AUDIT_OUT:-$ROOT/target/table-audit/retrieval}"
TOP_K="${KB_EVAL_TOP_K:-10}"

[[ -d "$HOME_DIR" ]] || { echo "table-retrieval: missing KB_HOME $HOME_DIR" >&2; exit 2; }
[[ -f "$JAR" ]] || { echo "table-retrieval: missing $JAR; run mvn package" >&2; exit 2; }
[[ -f "$EVAL_FILE" ]] || { echo "table-retrieval: missing $EVAL_FILE" >&2; exit 2; }
# KbInstanceLock uses FileChannel.tryLock (fcntl), not flock, and never
# deletes .kb.lock. The process id in instance.json is the portable signal;
# the JVM's own KbInstanceLockException remains the backstop.
if [[ -f "$HOME_DIR/instance.json" ]]; then
    pid="$(python3 - "$HOME_DIR/instance.json" <<'PY'
import json, sys
try:
    print(json.load(open(sys.argv[1])).get("pid", ""))
except Exception:
    print("")
PY
)"
    if [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null; then
        echo "table-retrieval: stop serve (pid $pid) for $HOME_DIR first" >&2
        exit 2
    fi
fi

mkdir -p "$OUT"
rm -f "$OUT/eval-report.json" "$OUT/eval-report.md" "$OUT/eval-diagnostics.md" \
    "$OUT/eval-table-diagnostics.json" "$OUT/run.log" "$OUT/retrieval.md"
KB_HOME="$HOME_DIR" java -Xms512m -Xmx3g -jar "$JAR" \
    --kb.home="$HOME_DIR" \
    --kb.mode=eval \
    --kb.eval.file="$EVAL_FILE" \
    --kb.eval.mode=hybrid \
    --kb.eval.top-k="$TOP_K" \
    --kb.eval.diagnostics=true \
    --kb.eval.output-dir="$OUT" >"$OUT/run.log" 2>&1

python3 - "$OUT/eval-diagnostics.md" "$OUT/retrieval.md" "$TOP_K" "$OUT/eval-report.json" <<'PY'
import json, re, sys
diag, out, topk, report_json = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
text = open(diag, encoding='utf-8').read()
rows = []
for section in re.split(r'\n## ', text):
    match = re.match(r'([^ ]+) \(table\)', section)
    if not match:
        continue
    question = match.group(1)
    rank_match = re.search(r'^- Rank: (\d+|MISS)$', section, re.MULTILINE)
    section_rank = 0 if not rank_match or rank_match.group(1) == 'MISS' else int(rank_match.group(1))
    term_hit = bool(re.search(r'^- Term hit anywhere in top-k: true$', section, re.MULTILINE))
    doc_term_hit = bool(re.search(r'^- Doc term hit in top-k: true$', section, re.MULTILINE))
    section_term_hit = bool(re.search(r'^- Section term hit in top-k: true$', section, re.MULTILINE))
    hits = [line for line in section.splitlines()
            if line.startswith('| ') and re.match(r'\|\s*\d+\s*\|', line)]
    table_rank = None
    for rank, line in enumerate(hits[:int(topk)], 1):
        cells = [cell.strip() for cell in line.strip('|').split('|')]
        if len(cells) >= 6 and cells[4].lower() == 'table':
            table_rank = rank
            break
    rows.append((question, section_rank, term_hit, doc_term_hit, section_term_hit,
                 table_rank, len(hits)))

def corpus_fingerprint(path):
    """Fingerprint from the eval report; old reports without one stay valid."""
    try:
        with open(path, encoding='utf-8') as handle:
            report = json.load(handle)
    except (OSError, ValueError):
        return None
    value = report.get('corpus_fingerprint')
    if value:
        return str(value)
    corpus = report.get('corpus') or {}
    keys = ('chunks', 'documents', 'derbyRev', 'indexGeneration')
    if not any(corpus.get(key) is not None for key in keys):
        return None
    return ':'.join('?' if corpus.get(key) is None else str(corpus[key]) for key in keys)

def count(index):
    return sum(1 for row in rows if row[index])

fingerprint = corpus_fingerprint(report_json)

with open(out, 'w', encoding='utf-8') as report:
    report.write('# Table-evidence baseline\n\n')
    report.write(f'- Questions: {len(rows)}\n')
    if fingerprint:
        report.write(f'- Corpus fingerprint: {fingerprint}\n')
    report.write(f'- Section hit in top-{topk}: {count(1)}\n')
    report.write(f'- Term hit anywhere in top-{topk}: {count(2)}\n')
    report.write(f'- Doc term hit in top-{topk}: {count(3)}\n')
    report.write(f'- Section term hit in top-{topk}: {count(4)}\n')
    report.write(f'- TABLE chunk hit in top-{topk}: {count(5)}\n\n')
    report.write('| Question | Section rank | Term hit | Doc term hit | Section term hit '
                 '| TABLE rank | Hits |\n')
    report.write('|---|---:|---|---|---|---:|---:|\n')
    for question, section_rank, term_hit, doc_term_hit, section_term_hit, table_rank, hits in rows:
        report.write(f'| {question} | {section_rank or "none"} | '
                     f'{"yes" if term_hit else "no"} | '
                     f'{"yes" if doc_term_hit else "no"} | '
                     f'{"yes" if section_term_hit else "no"} | '
                     f'{table_rank if table_rank else "none"} | {hits} |\n')
print(f"table-retrieval: section={count(1)}/{len(rows)} "
      f"term={count(2)}/{len(rows)} doc_term={count(3)}/{len(rows)} "
      f"section_term={count(4)}/{len(rows)} table={count(5)}/{len(rows)}")
PY

echo "table-retrieval: report $OUT/retrieval.md"
