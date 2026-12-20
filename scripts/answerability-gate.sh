#!/usr/bin/env bash
# Release-Gate für das Answerability-Gate: prüft FPR und TPR eines Eval-Laufs
# gegen absolute Schwellen. Rein lesend; in <run-dir> und <baseline-dir> wird
# nichts geschrieben.
#
# Usage:
#   scripts/answerability-gate.sh <run-dir> [baseline-dir] [Optionen]
#
# Optionen:
#   --rule=<name>         Gate-Zeile aus answerability.json (Default: strict)
#   --allow-corpus-drift  Corpus-Fingerprint-Abweichung bewusst ignorieren
#
# Ohne baseline-dir wird nur gegen die absoluten Schwellen geprüft. Mit
# baseline-dir muss zusätzlich der Corpus-Fingerprint aus eval-report.json
# übereinstimmen (sonst Exit 2), und die Baseline-Werte werden als Delta
# ausgewiesen.
#
# Schwellen (absolut, Default aus dem Plan):
#   KB_ANSWERABILITY_MAX_FPR  Default 0.10
#   KB_ANSWERABILITY_MIN_TPR  Default 0.90
#
# Exit: 0 = grün, 2 = Schwelle verletzt, Artefakt fehlt/kaputt oder
#       abweichender Corpus-Fingerprint.
set -euo pipefail

export LC_ALL=C

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MAX_FPR="${KB_ANSWERABILITY_MAX_FPR:-0.10}"
MIN_TPR="${KB_ANSWERABILITY_MIN_TPR:-0.90}"
# Per-product/per-language buckets need a minimum sample before they can block;
# a bucket with 3 probes has a confidence interval far wider than the threshold.
MIN_BUCKET_PROBES="${KB_ANSWERABILITY_MIN_BUCKET_PROBES:-20}"
RULE="strict"
ALLOW_CORPUS_DRIFT=0

fail() {
    echo "answerability-gate: $*" >&2
    exit 2
}

usage() {
    cat <<'EOF'
answerability-gate: Release-Gate für FPR/TPR des Answerability-Gates

Usage: scripts/answerability-gate.sh <run-dir> [baseline-dir] [Optionen]

  run-dir               Verzeichnis mit answerability.json (und eval-report.json)
  baseline-dir          Referenz-Lauf für Corpus-Fingerprint und Delta
  --rule=<name>         Gate-Zeile (Default: strict)
  --allow-corpus-drift  Metriken trotz abweichendem Corpus-Fingerprint vergleichen

Schwellen: KB_ANSWERABILITY_MAX_FPR (Default 0.10),
           KB_ANSWERABILITY_MIN_TPR (Default 0.90)
Exit: 0 = grün, 2 = Schwelle verletzt, Artefakt fehlt/kaputt oder
      abweichender Corpus-Fingerprint
EOF
}

POSITIONAL=()
for arg in "$@"; do
    case "$arg" in
        --allow-corpus-drift) ALLOW_CORPUS_DRIFT=1 ;;
        --rule=*) RULE="${arg#*=}" ;;
        -h|--help) usage; exit 0 ;;
        -*) usage >&2; fail "unbekannte Option: $arg" ;;
        *) POSITIONAL+=("$arg") ;;
    esac
done
RUN_DIR="${POSITIONAL[0]:-}"
BASELINE_DIR="${POSITIONAL[1]:-}"

if [[ -z "$RUN_DIR" ]]; then
    usage >&2
    exit 2
fi
if [[ -z "$RULE" ]]; then
    fail "--rule darf nicht leer sein"
fi

command -v jq >/dev/null 2>&1 || fail "jq fehlt im PATH"
[[ -d "$RUN_DIR" ]] || fail "Lauf-Verzeichnis fehlt: $RUN_DIR"
if [[ -n "$BASELINE_DIR" ]]; then
    [[ -d "$BASELINE_DIR" ]] || fail "Baseline-Verzeichnis fehlt: $BASELINE_DIR"
fi

for expr in "KB_ANSWERABILITY_MAX_FPR:$MAX_FPR" "KB_ANSWERABILITY_MIN_TPR:$MIN_TPR"; do
    value="${expr#*:}"
    awk -v v="$value" 'BEGIN { exit !(v ~ /^[0-9]+([.][0-9]+)?$/) }' \
        || fail "${expr%%:*} ist keine Zahl: $value"
done
[[ "$MIN_BUCKET_PROBES" =~ ^[0-9]+$ ]] \
    || fail "KB_ANSWERABILITY_MIN_BUCKET_PROBES ist keine Ganzzahl: $MIN_BUCKET_PROBES"

find_artifact() {
    local dir="$1" name="$2" found
    found="$(find "$dir" -maxdepth 2 -type f -name "$name" | sort | head -n 1)"
    [[ -n "$found" ]] || return 1
    printf '%s\n' "$found"
}

# Vergleicht die corpus-Objekte zweier eval-reports und setzt FP_STATE auf
# same | legacy (beide ohne Fingerprint) | drift. FP_DETAIL nennt die
# abweichenden Felder.
compare_fingerprints() {
    local base_report="$1" run_report="$2" base_fp run_fp missing_side
    base_fp="$(jq -c '.corpus // empty' "$base_report")"
    run_fp="$(jq -c '.corpus // empty' "$run_report")"
    FP_DETAIL=""
    if [[ -z "$base_fp" && -z "$run_fp" ]]; then
        FP_STATE="legacy"
        return 0
    fi
    if [[ -z "$base_fp" || -z "$run_fp" ]]; then
        if [[ -z "$base_fp" ]]; then
            missing_side="Baseline"
        else
            missing_side="Lauf"
        fi
        FP_STATE="drift"
        FP_DETAIL="Fingerprint fehlt im $missing_side"
        return 0
    fi
    if [[ "$(jq -S -c <<<"$base_fp")" == "$(jq -S -c <<<"$run_fp")" ]]; then
        FP_STATE="same"
        return 0
    fi
    FP_STATE="drift"
    FP_DETAIL="$(jq -n --argjson b "$base_fp" --argjson r "$run_fp" '
        (($b | keys_unsorted) + ($r | keys_unsorted) | unique) as $keys
        | [ $keys[] as $k
            | select((($b[$k]) // null) != (($r[$k]) // null))
            | "\($k): \($b[$k] // "-") -> \($r[$k] // "-")" ]
        | join(", ")')"
}

RUN_REPORT="$(find_artifact "$RUN_DIR" answerability.json)" \
    || fail "answerability.json fehlt in $RUN_DIR"

# Eine Zeile je Gate; fehlt die angeforderte Regel, ist der Lauf unbrauchbar.
row="$(jq -c --arg rule "$RULE" \
    '(.rules // []) | map(select(.rule == $rule)) | .[0] // empty' \
    "$RUN_REPORT")"
[[ -n "$row" ]] || fail "Gate '$RULE' fehlt in $RUN_REPORT"

fpr="$(jq -r '.fpr' <<<"$row")"
tpr="$(jq -r '.tpr' <<<"$row")"
tp="$(jq -r '.tp' <<<"$row")"
fp="$(jq -r '.fp' <<<"$row")"
fn="$(jq -r '.fn' <<<"$row")"
tn="$(jq -r '.tn' <<<"$row")"
precision="$(jq -r '.precision' <<<"$row")"

echo "answerability-gate: run=$RUN_DIR"
echo "answerability-gate: rule=$RULE"
echo "answerability-gate: Schwellen FPR <= $MAX_FPR, TPR >= $MIN_TPR"
if [[ -n "$BASELINE_DIR" ]]; then
    echo "answerability-gate: baseline=$BASELINE_DIR"
fi
echo

corpus_drift=0
if [[ -n "$BASELINE_DIR" ]]; then
    run_eval_report="$(find_artifact "$RUN_DIR" eval-report.json)" \
        || fail "eval-report.json fehlt in $RUN_DIR (Corpus-Fingerprint)"
    base_eval_report="$(find_artifact "$BASELINE_DIR" eval-report.json)" \
        || fail "eval-report.json fehlt in $BASELINE_DIR (Corpus-Fingerprint)"
    compare_fingerprints "$base_eval_report" "$run_eval_report"
    case "$FP_STATE" in
        legacy)
            echo "answerability-gate: Warnung: kein Corpus-Fingerprint," \
                "Vergleich ohne Korpus-Prüfung" >&2
            ;;
        drift)
            if (( ALLOW_CORPUS_DRIFT )); then
                echo "answerability-gate: Warnung: Corpus-Drift erlaubt: $FP_DETAIL" >&2
            else
                echo "answerability-gate: Corpus-Fingerprint weicht ab: $FP_DETAIL" >&2
                echo "answerability-gate: Vergleich verweigert;" \
                    "--allow-corpus-drift erzwingt den Metrikvergleich." >&2
                corpus_drift=1
            fi
            ;;
    esac

    base_report="$(find_artifact "$BASELINE_DIR" answerability.json)" \
        || fail "answerability.json fehlt in $BASELINE_DIR"
    base_row="$(jq -c --arg rule "$RULE" \
        '(.rules // []) | map(select(.rule == $rule)) | .[0] // empty' \
        "$base_report")"
    if [[ -n "$base_row" ]]; then
        base_fpr="$(jq -r '.fpr' <<<"$base_row")"
        base_tpr="$(jq -r '.tpr' <<<"$base_row")"
    fi
fi

if (( corpus_drift )); then
    echo "answerability-gate: ROT (Baseline gehört zu anderem Korpus;" \
        "--allow-corpus-drift zum Erzwingen)" >&2
    exit 2
fi

printf '%-8s %4s %4s %4s %4s %8s %8s %9s' \
    "Gate" "TP" "FP" "FN" "TN" "FPR" "TPR" "Precision"
if [[ -n "${base_row:-}" ]]; then
    printf ' %10s %10s' "FPR alt" "TPR alt"
fi
printf ' %s\n' "Status"

status="OK"
if awk -v f="$fpr" -v t="$tpr" -v mf="$MAX_FPR" -v mt="$MIN_TPR" \
    'BEGIN { exit !(f > mf + 1e-9 || t < mt - 1e-9) }'; then
    status="ROT"
fi

printf '%-8s %4s %4s %4s %4s %7.1f%% %7.1f%% %8.1f%%' \
    "$RULE" "$tp" "$fp" "$fn" "$tn" \
    "$(awk -v v="$fpr" 'BEGIN { print v * 100 }')" \
    "$(awk -v v="$tpr" 'BEGIN { print v * 100 }')" \
    "$(awk -v v="$precision" 'BEGIN { print v * 100 }')"
if [[ -n "${base_row:-}" ]]; then
    printf ' %9.1f%% %9.1f%%' \
        "$(awk -v v="$base_fpr" 'BEGIN { print v * 100 }')" \
        "$(awk -v v="$base_tpr" 'BEGIN { print v * 100 }')"
fi
printf ' %s\n\n' "$status"

if [[ "$status" == "ROT" ]]; then
    echo "answerability-gate: ROT (Schwelle verletzt)" >&2
    exit 2
fi

# Per-product/per-language FPR stratification. A bucket with at least
# MIN_BUCKET_PROBES probes must stay within MAX_FPR; smaller buckets are
# reported as INFO because their confidence interval is too wide to block.
# The aggregate row above stays authoritative for TPR; buckets only expose a
# hidden FPR spike in one product or language.
bucket_red=0
bucket_rows="$(jq -r '
    ["byProduct", "byLang"][] as $b
    | (.[$b] // {}) | to_entries[]
    | [$b, .key, (.value.probes // 0), (.value.falsePositives // 0),
       (.value.fpr // 0)]
    | @tsv
' "$RUN_REPORT")"
if [[ -n "$bucket_rows" ]]; then
    echo "answerability-gate: Stratifizierung FPR je Bucket" \
        "(Schwelle nur ab $MIN_BUCKET_PROBES Probes)"
    printf '%-10s %-12s %6s %4s %7s %s\n' \
        "Bucket" "Key" "Probes" "FP" "FPR" "Status"
    while IFS=$'\t' read -r bucket key probes fps bucket_fpr; do
        [[ -n "$key" ]] || continue
        bucket_status="OK"
        if (( probes < MIN_BUCKET_PROBES )); then
            bucket_status="INFO"
        elif awk -v f="$bucket_fpr" -v mf="$MAX_FPR" \
            'BEGIN { exit !(f > mf + 1e-9) }'; then
            bucket_status="ROT"
            bucket_red=1
        fi
        printf '%-10s %-12s %6s %4s %6.1f%% %s\n' \
            "$bucket" "$key" "$probes" "$fps" \
            "$(awk -v v="$bucket_fpr" 'BEGIN { print v * 100 }')" \
            "$bucket_status"
    done <<<"$bucket_rows"
    echo
fi

if (( bucket_red )); then
    echo "answerability-gate: ROT (Bucket-FPR verletzt)" >&2
    exit 2
fi
echo "answerability-gate: GRÜN"
exit 0
