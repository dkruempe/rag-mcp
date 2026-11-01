#!/usr/bin/env bash
# Release-Gate für die Suchqualität: vergleicht die Eval-Reports eines Laufs mit
# einer Baseline. Rein lesend; in <run-dir> und <baseline-dir> wird nichts
# geschrieben. Zugeordnet wird über den Basename von `evalFile` im Report, damit
# absolute Pfade aus verschiedenen Homes zusammenpassen.
#
# Usage:
#   scripts/eval-gate.sh <run-dir> [baseline-dir]
#
# Ohne baseline-dir gilt $KB_HOME/eval/baseline (KB_HOME Default: ./data).
# Schwellen (Regression = Baseline - neu > Schwelle):
#   KB_EVAL_MAX_MRR_DROP     Default 0.02
#   KB_EVAL_MAX_RECALL_DROP  Default 0.02
#
# Exit: 0 = grün, 1 = Regression, 2 = fehlender/kaputter Report.
set -euo pipefail

# Dezimalpunkt statt Komma, damit awk/jq-Ausgaben und Schwellen unabhaengig von
# der Host-Locale vergleichbar bleiben.
export LC_ALL=C

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUN_DIR="${1:-}"
BASELINE_DIR="${2:-${KB_HOME:-$ROOT/data}/eval/baseline}"
MAX_MRR_DROP="${KB_EVAL_MAX_MRR_DROP:-0.02}"
MAX_RECALL_DROP="${KB_EVAL_MAX_RECALL_DROP:-0.02}"

usage() {
    cat <<'EOF'
eval-gate: Release-Gate für Eval-Reports

Usage: scripts/eval-gate.sh <run-dir> [baseline-dir]

  run-dir       Verzeichnis mit <set>/eval-report.json
  baseline-dir  Referenz-Reports (Default: $KB_HOME/eval/baseline)

Schwellen: KB_EVAL_MAX_MRR_DROP, KB_EVAL_MAX_RECALL_DROP (Default je 0.02)
Exit: 0 = grün, 1 = Regression, 2 = fehlender/kaputter Report
EOF
}

fail() {
    echo "eval-gate: $*" >&2
    exit 2
}

if [[ -z "$RUN_DIR" ]]; then
    usage >&2
    exit 2
fi

command -v jq >/dev/null 2>&1 || fail "jq fehlt im PATH"
[[ -d "$RUN_DIR" ]] || fail "Lauf-Verzeichnis fehlt: $RUN_DIR"
[[ -d "$BASELINE_DIR" ]] || fail "Baseline-Verzeichnis fehlt: $BASELINE_DIR"

for expr in "KB_EVAL_MAX_MRR_DROP:$MAX_MRR_DROP" "KB_EVAL_MAX_RECALL_DROP:$MAX_RECALL_DROP"; do
    value="${expr#*:}"
    awk -v v="$value" 'BEGIN { exit !(v ~ /^[0-9]+([.][0-9]+)?$/) }' \
        || fail "${expr%%:*} ist keine Zahl: $value"
done

# Ein Report gilt nur als gültig, wenn evalFile, recallAtK und mrrAtK den
# erwarteten Typ haben. Alles andere wird als kaputt gemeldet statt still
# übersprungen.
scan_reports() {
    local dir="$1" report eval_file set_name
    while IFS= read -r report; do
        if ! jq -e '((.evalFile | type) == "string")
                    and ((.recallAtK | type) == "number")
                    and ((.mrrAtK | type) == "number")' "$report" >/dev/null 2>&1; then
            printf '?\t%s\n' "$report"
            continue
        fi
        eval_file="$(jq -r '.evalFile' "$report")"
        set_name="$(basename -- "$eval_file")"
        printf '%s\t%s\n' "$set_name" "$report"
    done < <(find "$dir" -maxdepth 2 -type f -name 'eval-report.json' | sort)
}

declare -A RUN_REPORTS=() BASE_REPORTS=()
problems=0

while IFS=$'\t' read -r set_name report; do
    if [[ "$set_name" == "?" ]]; then
        echo "eval-gate: kaputter Report: $report" >&2
        problems=1
        continue
    fi
    if [[ -n "${RUN_REPORTS[$set_name]:-}" ]]; then
        echo "eval-gate: doppelter Report für $set_name:" \
            "${RUN_REPORTS[$set_name]} und $report" >&2
        problems=1
        continue
    fi
    RUN_REPORTS[$set_name]="$report"
done < <(scan_reports "$RUN_DIR")

while IFS=$'\t' read -r set_name report; do
    if [[ "$set_name" == "?" ]]; then
        echo "eval-gate: kaputter Baseline-Report: $report" >&2
        problems=1
        continue
    fi
    if [[ -n "${BASE_REPORTS[$set_name]:-}" ]]; then
        echo "eval-gate: doppelter Baseline-Report für $set_name:" \
            "${BASE_REPORTS[$set_name]} und $report" >&2
        problems=1
        continue
    fi
    BASE_REPORTS[$set_name]="$report"
done < <(scan_reports "$BASELINE_DIR")

mapfile -t SETS < <(
    {
        for key in "${!RUN_REPORTS[@]}"; do printf '%s\n' "$key"; done
        for key in "${!BASE_REPORTS[@]}"; do printf '%s\n' "$key"; done
    } | sort -u
)

if (( ${#SETS[@]} == 0 )); then
    fail "keine eval-report.json in $RUN_DIR und $BASELINE_DIR"
fi

echo "eval-gate: run=$RUN_DIR"
echo "eval-gate: baseline=$BASELINE_DIR"
echo "eval-gate: Schwellen recall=$MAX_RECALL_DROP mrr=$MAX_MRR_DROP"
echo
printf '%-30s %10s %10s %8s %9s %9s %8s %s\n' \
    "Set" "Recall alt" "Recall neu" "Delta" "MRR alt" "MRR neu" "Delta" "Status"
printf '%-30s %10s %10s %8s %9s %9s %8s %s\n' \
    "------------------------------" "----------" "----------" "--------" \
    "---------" "---------" "--------" "------"

regressions=0
missing=0

for set_name in "${SETS[@]}"; do
    run_report="${RUN_REPORTS[$set_name]:-}"
    base_report="${BASE_REPORTS[$set_name]:-}"

    if [[ -z "$run_report" ]]; then
        printf '%-30s %s\n' "$set_name" "FEHLT IM LAUF"
        missing=1
        continue
    fi
    if [[ -z "$base_report" ]]; then
        printf '%-30s %s\n' "$set_name" "OHNE BASELINE"
        missing=1
        continue
    fi

    base_recall="$(jq -r '.recallAtK' "$base_report")"
    base_mrr="$(jq -r '.mrrAtK' "$base_report")"
    run_recall="$(jq -r '.recallAtK' "$run_report")"
    run_mrr="$(jq -r '.mrrAtK' "$run_report")"

    metrics="$(awk \
        -v br="$base_recall" -v bm="$base_mrr" \
        -v nr="$run_recall" -v nm="$run_mrr" \
        -v rt="$MAX_RECALL_DROP" -v mt="$MAX_MRR_DROP" 'BEGIN {
            # Epsilon: 0.90-0.88 ergibt in IEEE 0.020000000000000018 und waere
            # sonst knapp ueber einer Schwelle von exakt 0.02.
            status = ((br - nr) > rt + 1e-9 || (bm - nm) > mt + 1e-9) ? "REGRESSION" : "OK";
            printf "%.3f %.3f %+.3f %.3f %.3f %+.3f %s", \
                br, nr, nr - br, bm, nm, nm - bm, status;
        }')"
    read -r base_recall run_recall recall_delta base_mrr run_mrr mrr_delta status <<< "$metrics"

    printf '%-30s %10s %10s %8s %9s %9s %8s %s\n' \
        "$set_name" "$base_recall" "$run_recall" "$recall_delta" \
        "$base_mrr" "$run_mrr" "$mrr_delta" "$status"

    if [[ "$status" == "REGRESSION" ]]; then
        regressions=1
    fi
done

echo
if (( missing || problems )); then
    echo "eval-gate: ROT (unvollständige oder kaputte Reports)" >&2
    exit 2
fi
if (( regressions )); then
    echo "eval-gate: ROT (Regression über Schwelle)" >&2
    exit 1
fi
echo "eval-gate: GRÜN"
exit 0
