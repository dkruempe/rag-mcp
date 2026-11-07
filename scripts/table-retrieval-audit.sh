#!/usr/bin/env bash
# Table-evidence baseline: run the chunking eval with diagnostics and report
# whether `category: table` questions reach a TABLE chunk in the top-k.
#
#   KB_HOME=./data scripts/table-retrieval-audit.sh
#
# The KB home must be stopped (eval takes the single-writer lock). Output:
#   target/table-audit/retrieval.md
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HOME_DIR="${KB_HOME:-$ROOT/data}"
JAR="${KB_JAR:-$ROOT/target/kb.jar}"
EVAL_FILE="${KB_EVAL_FILE:-$ROOT/src/test/resources/eval/questions-ibm-chunking.yaml}"
OUT="${KB_TABLE_AUDIT_OUT:-$ROOT/target/table-audit/retrieval}"
TOP_K="${KB_EVAL_TOP_K:-10}"

[[ -d "$HOME_DIR" ]] || { echo "table-retrieval: missing KB_HOME $HOME_DIR" >&2; exit 2; }
[[ -f "$JAR" ]] || { echo "table-retrieval: missing $JAR; run mvn package" >&2; exit 2; }
[[ -f "$EVAL_FILE" ]] || { echo "table-retrieval: missing $EVAL_FILE" >&2; exit 2; }
if [[ -f "$HOME_DIR/instance.json" ]]; then
    echo "table-retrieval: stop serve for $HOME_DIR first" >&2
    exit 2
fi

mkdir -p "$OUT"
rm -f "$OUT/eval-report.json" "$OUT/eval-report.md" "$OUT/eval-diagnostics.md" \
    "$OUT/run.log" "$OUT/retrieval.md"
KB_HOME="$HOME_DIR" java -Xms512m -Xmx3g -jar "$JAR" \
    --kb.home="$HOME_DIR" \
    --kb.mode=eval \
    --kb.eval.file="$EVAL_FILE" \
    --kb.eval.mode=hybrid \
    --kb.eval.top-k="$TOP_K" \
    --kb.eval.diagnostics=true \
    --kb.eval.output-dir="$OUT" >"$OUT/run.log" 2>&1

python3 - "$OUT/eval-diagnostics.md" "$OUT/retrieval.md" "$TOP_K" <<'PY'
import re, sys
diag, out, topk = sys.argv[1], sys.argv[2], sys.argv[3]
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
    hits = [line for line in section.splitlines()
            if line.startswith('| ') and re.match(r'\|\s*\d+\s*\|', line)]
    table_rank = None
    for rank, line in enumerate(hits[:int(topk)], 1):
        cells = [cell.strip() for cell in line.strip('|').split('|')]
        if len(cells) >= 6 and cells[4].lower() == 'table':
            table_rank = rank
            break
    rows.append((question, section_rank, term_hit, table_rank, len(hits)))

with open(out, 'w', encoding='utf-8') as report:
    report.write('# Table-evidence baseline\n\n')
    report.write(f'- Questions: {len(rows)}\n')
    report.write(f'- Section hit in top-{topk}: {sum(1 for _, s, _, _, _ in rows if s)}\n')
    report.write(f'- Term hit anywhere in top-{topk}: {sum(1 for _, _, t, _, _ in rows if t)}\n')
    report.write(f'- TABLE chunk hit in top-{topk}: {sum(1 for _, _, _, r, _ in rows if r)}\n\n')
    report.write('| Question | Section rank | Term hit | TABLE rank | Hits |\n')
    report.write('|---|---:|---|---:|---:|\n')
    for question, section_rank, term_hit, table_rank, count in rows:
        report.write(f'| {question} | {section_rank or "none"} | '
                     f'{"yes" if term_hit else "no"} | '
                     f'{table_rank if table_rank else "none"} | {count} |\n')
print(f"table-retrieval: section={sum(1 for _, s, _, _, _ in rows if s)}/{len(rows)} "
      f"term={sum(1 for _, _, t, _, _ in rows if t)}/{len(rows)} "
      f"table={sum(1 for _, _, _, r, _ in rows if r)}/{len(rows)}")
PY

echo "table-retrieval: report $OUT/retrieval.md"
