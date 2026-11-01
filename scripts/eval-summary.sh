#!/usr/bin/env bash
# Summarise the eval reports from a reload run.
#
# Usage: scripts/eval-summary.sh [DATA_EVAL_RUN_DIR]
# Without an argument, uses the newest data/eval/reload-* directory.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUN="${1:-}"
if [[ -z "$RUN" ]]; then
    RUN="$(find "$ROOT/data/eval" -maxdepth 1 -type d -name 'reload-*' \
        -printf '%T@ %p\n' 2>/dev/null | sort -nr | head -1 | cut -d' ' -f2-)"
fi
if [[ -z "$RUN" || ! -d "$RUN" ]]; then
    echo "eval-summary: no reload run found" >&2
    exit 2
fi

echo "# Eval summary"
echo
echo "- Run: $RUN"
echo
printf '| Set | Questions | Recall@10 | MRR@10 | Strict Recall | Strict MRR | p95 | Citations | Terms |\n'
printf '|---|---:|---:|---:|---:|---:|---:|---:|---:|\n'

for name in ibm spring spring-batch chunking de-freeform; do
    file="$RUN/$name/eval-report.md"
    [[ -f "$file" ]] || continue
    questions="$(sed -n 's/^- Questions: \([0-9]*\).*/\1/p' "$file" | head -1)"
    recall="$(awk -F'|' '/\| Recall@10 / {gsub(/ /,"",$3); print $3; exit}' "$file")"
    mrr="$(awk -F'|' '/\| MRR@10 / {gsub(/ /,"",$3); print $3; exit}' "$file")"
    strict_recall="$(awk -F'|' '/Strict.*Recall|\| Recall@10 \(strict substring\) / {gsub(/ /,"",$3); print $3; exit}' "$file")"
    strict_mrr="$(awk -F'|' '/Strict.*MRR|\| MRR@10 \(strict substring\) / {gsub(/ /,"",$3); print $3; exit}' "$file")"
    p95="$(awk -F'|' '/\| p95 latency / {gsub(/ /,"",$3); print $3; exit}' "$file")"
    citations="$(awk -F'|' '/Citation resolvable/ {gsub(/^ +| +$/,"",$3); print $3; exit}' "$file")"
    terms="$(awk -F'|' '/Expected terms found/ {gsub(/^ +| +$/,"",$3); print $3; exit}' "$file")"
    printf '| %s | %s | %s | %s | %s | %s | %s | %s | %s |\n' \
        "$name" "$questions" "$recall" "$mrr" "$strict_recall" "$strict_mrr" \
        "$p95" "$citations" "$terms"
done

echo
echo "Reports:"
for name in ibm spring spring-batch chunking de-freeform; do
    [[ -f "$RUN/$name/eval-report.md" ]] && echo "- [$name]($RUN/$name/eval-report.md)"
done
