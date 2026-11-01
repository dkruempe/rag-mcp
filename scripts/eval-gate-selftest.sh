#!/usr/bin/env bash
# Selbsttest für scripts/eval-gate.sh. Erzeugt synthetische Reports unter
# ${TMPDIR:-/tmp/opencode} und prüft drei Fälle:
#   1. identische Reports              -> Exit 0
#   2. MRR fällt um 0.03               -> Exit 1
#   3. Report fehlt                    -> Exit 2
# Schreibt nichts ins Repository.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GATE="$ROOT/scripts/eval-gate.sh"
TMP_BASE="${TMPDIR:-/tmp/opencode}"
mkdir -p "$TMP_BASE"
WORK="$(mktemp -d "$TMP_BASE/eval-gate-selftest.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT

write_report() {
    local file="$1" recall="$2" mrr="$3"
    mkdir -p "$(dirname "$file")"
    cat > "$file" <<EOF
{
  "evalFile" : "/srv/kb/src/main/resources/eval/questions-ibm.yaml",
  "recallAtK" : $recall,
  "mrrAtK" : $mrr
}
EOF
}

write_report "$WORK/baseline/ibm/eval-report.json" 0.950 0.800
write_report "$WORK/run-ok/ibm/eval-report.json" 0.950 0.800
write_report "$WORK/run-mrr/ibm/eval-report.json" 0.950 0.770
mkdir -p "$WORK/run-missing/ibm"

fails=0

run_case() {
    local expected="$1" label="$2" run_dir="$3" output code
    set +e
    output="$("$GATE" "$run_dir" "$WORK/baseline" 2>&1)"
    code=$?
    set -e
    if [[ "$code" -eq "$expected" ]]; then
        printf 'PASS  %-28s Exit %s\n' "$label" "$code"
    else
        printf 'FAIL  %-28s Exit %s (erwartet %s)\n' "$label" "$code" "$expected"
        printf '%s\n' "$output" | sed 's/^/      /'
        fails=$((fails + 1))
    fi
}

run_case 0 "grün (identisch)" "$WORK/run-ok"
run_case 1 "MRR -0.03" "$WORK/run-mrr"
run_case 2 "fehlender Report" "$WORK/run-missing"

echo
if (( fails > 0 )); then
    echo "eval-gate-selftest: $fails Fall/Fälle fehlgeschlagen" >&2
    exit 1
fi
echo "eval-gate-selftest: alle Fälle grün"
