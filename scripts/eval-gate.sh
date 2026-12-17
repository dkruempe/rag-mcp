#!/usr/bin/env bash
# Release-Gate für die Suchqualität: vergleicht die Eval-Reports eines Laufs mit
# einer Baseline. Rein lesend; in <run-dir> und <baseline-dir> wird nichts
# geschrieben. Zugeordnet wird über den Basename von `evalFile` im Report, damit
# absolute Pfade aus verschiedenen Homes zusammenpassen.
#
# Usage:
#   scripts/eval-gate.sh <run-dir> [baseline-dir] [--allow-corpus-drift]
#
# Ohne baseline-dir gilt $KB_HOME/eval/baseline (KB_HOME Default: ./data).
# Zusätzlich zum Basename des Eval-Files müssen Report-Vertrag (eval_file_sha256,
# topK, mode, ignoreProduct, Fragezahlen, runConfig bei beidseitiger Präsenz)
# und Corpus-/Content-Fingerprint (corpus + contentSha) übereinstimmen.
# Abweichung (oder ein einseitig fehlender Fingerprint) wird mit Exit 2
# verweigert; --allow-corpus-drift erzwingt nur den Corpus-Metrikvergleich,
# nicht einen Vertrags-/Konfigurations-Mismatch.
# Schwellen (Regression = Baseline - neu > Schwelle):
#   KB_EVAL_MAX_MRR_DROP     Default 0.02
#   KB_EVAL_MAX_RECALL_DROP  Default 0.02
#
# Exit: 0 = grün, 1 = Regression, 2 = fehlender/kaputter Report oder
#       abweichender Corpus-Fingerprint.
set -euo pipefail

# Dezimalpunkt statt Komma, damit awk/jq-Ausgaben und Schwellen unabhaengig von
# der Host-Locale vergleichbar bleiben.
export LC_ALL=C

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MAX_MRR_DROP="${KB_EVAL_MAX_MRR_DROP:-0.02}"
MAX_RECALL_DROP="${KB_EVAL_MAX_RECALL_DROP:-0.02}"
ALLOW_CORPUS_DRIFT=0

fail() {
    echo "eval-gate: $*" >&2
    exit 2
}

usage() {
    cat <<'EOF'
eval-gate: Release-Gate für Eval-Reports

Usage: scripts/eval-gate.sh <run-dir> [baseline-dir] [--allow-corpus-drift]

  run-dir               Verzeichnis mit <set>/eval-report.json
  baseline-dir          Referenz-Reports (Default: $KB_HOME/eval/baseline)
  --allow-corpus-drift  Metriken trotz abweichendem Corpus-Fingerprint vergleichen
                        (Report-Vertrag muss trotzdem übereinstimmen)

Schwellen: KB_EVAL_MAX_MRR_DROP, KB_EVAL_MAX_RECALL_DROP (Default je 0.02)
Exit: 0 = grün, 1 = Regression, 2 = fehlender/kaputter Report, Vertrags- oder
      Corpus-/Content-Fingerprint-Abweichung
EOF
}

POSITIONAL=()
for arg in "$@"; do
    case "$arg" in
        --allow-corpus-drift) ALLOW_CORPUS_DRIFT=1 ;;
        -h|--help) usage; exit 0 ;;
        -*) usage >&2; fail "unbekannte Option: $arg" ;;
        *) POSITIONAL+=("$arg") ;;
    esac
done
RUN_DIR="${POSITIONAL[0]:-}"
BASELINE_DIR="${POSITIONAL[1]:-${KB_HOME:-$ROOT/data}/eval/baseline}"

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

# Vergleicht Report-Vertragsfelder (Eval-Datei-Hash, topK, mode, ignoreProduct,
# Fragezahlen) und den Run-Konfigurationsblock, sofern beide Reports ihn haben.
# Setzt CONTRACT_DETAIL auf eine nicht-leere Beschreibung bei Abweichung.
compare_contract() {
    local base_report="$1" run_report="$2" details run_details
    details="$(jq -r -n --slurpfile b "$base_report" --slurpfile r "$run_report" '
        def field($doc; $k): if ($doc | has($k)) then $doc[$k] else null end;
        ($b[0]) as $b | ($r[0]) as $r
        | ["eval_file_sha256", "topK", "mode", "ignoreProduct",
           "totalQuestions", "validQuestions", "invalidQuestions"]
        | map(select(field($b; .) != field($r; .))
            | "\(.): \(field($b; .) // "-") -> \(field($r; .) // "-")")
        | join(", ")')"
    run_details="$(jq -r -n --slurpfile b "$base_report" --slurpfile r "$run_report" '
        ($b[0].runConfig // null) as $bc | ($r[0].runConfig // null) as $rc
        | if $bc != null and $rc != null and $bc != $rc then
            (($bc | keys_unsorted) + ($rc | keys_unsorted) | unique) as $keys
            | [ $keys[] as $k
                | select(($bc[$k] // null) != ($rc[$k] // null))
                | "runConfig.\($k): \($bc[$k] // "-") -> \($rc[$k] // "-")" ]
            | join(", ")
          else "" end')"
    CONTRACT_DETAIL="$details"
    if [[ -n "$run_details" ]]; then
        CONTRACT_DETAIL="${CONTRACT_DETAIL:+$CONTRACT_DETAIL; }$run_details"
    fi
}

# Vergleicht die corpus-Objekte zweier Reports und setzt FP_STATE auf
# same | legacy (beide ohne Fingerprint) | drift. FP_DETAIL nennt die
# abweichenden Felder. Die Content-SHA (contentSha / corpus_content_sha256 /
# letzter Abschnitt von corpus_fingerprint) muss explizit übereinstimmen.
compare_fingerprints() {
    local base_report="$1" run_report="$2" base_fp run_fp missing_side
    local base_content run_content base_top run_top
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
    base_content="$(jq -r '
        if ((.corpus | type) == "object" and (.corpus | has("contentSha"))
            and ((.corpus.contentSha | type) == "string")) then .corpus.contentSha
        elif (has("corpus_content_sha256") and ((.corpus_content_sha256 | type) == "string"))
            then .corpus_content_sha256
        elif (has("corpus_fingerprint") and ((.corpus_fingerprint | type) == "string"))
            then (.corpus_fingerprint | split(":") | last)
        else "" end' "$base_report")"
    run_content="$(jq -r '
        if ((.corpus | type) == "object" and (.corpus | has("contentSha"))
            and ((.corpus.contentSha | type) == "string")) then .corpus.contentSha
        elif (has("corpus_content_sha256") and ((.corpus_content_sha256 | type) == "string"))
            then .corpus_content_sha256
        elif (has("corpus_fingerprint") and ((.corpus_fingerprint | type) == "string"))
            then (.corpus_fingerprint | split(":") | last)
        else "" end' "$run_report")"
    if [[ -z "$base_content" || -z "$run_content" ]]; then
        if [[ -z "$base_content" ]]; then
            missing_side="Baseline"
        else
            missing_side="Lauf"
        fi
        FP_STATE="drift"
        FP_DETAIL="contentSha fehlt im $missing_side"
        return 0
    fi
    if [[ "$base_content" != "$run_content" ]]; then
        FP_STATE="drift"
        FP_DETAIL="contentSha: $base_content -> $run_content"
        return 0
    fi
    base_top="$(jq -r 'if (has("corpus_content_sha256") and ((.corpus_content_sha256 | type) == "string")) then .corpus_content_sha256 else "" end' "$base_report")"
    run_top="$(jq -r 'if (has("corpus_content_sha256") and ((.corpus_content_sha256 | type) == "string")) then .corpus_content_sha256 else "" end' "$run_report")"
    if [[ -n "$base_top" && -n "$run_top" && "$base_top" != "$run_top" ]]; then
        FP_STATE="drift"
        FP_DETAIL="corpus_content_sha256: $base_top -> $run_top"
        return 0
    fi
    if [[ "$(jq -S -c <<<"$base_fp")" == "$(jq -S -c <<<"$run_fp")" ]]; then
        FP_STATE="same"
        return 0
    fi
    FP_STATE="drift"
    FP_DETAIL="$(jq -r -n --argjson b "$base_fp" --argjson r "$run_fp" '
        (($b | keys_unsorted) + ($r | keys_unsorted) | unique) as $keys
        | [ $keys[] as $k
            | select((($b[$k]) // null) != (($r[$k]) // null))
            | "\($k): \($b[$k] // "-") -> \($r[$k] // "-")" ]
        | join(", ")')"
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
corpus_drift=0
contract_drift=0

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

    compare_contract "$base_report" "$run_report"
    if [[ -n "$CONTRACT_DETAIL" ]]; then
        printf '%-30s %s\n' "$set_name" "VERTRAG"
        echo "eval-gate: Report-Vertrag weicht ab für $set_name: $CONTRACT_DETAIL" >&2
        contract_drift=1
        continue
    fi

    compare_fingerprints "$base_report" "$run_report"
    case "$FP_STATE" in
        legacy)
            echo "eval-gate: Warnung: kein Corpus-Fingerprint für $set_name" \
                "(Legacy-Report, Vergleich ohne Korpus-Prüfung)" >&2
            ;;
        drift)
            if (( ALLOW_CORPUS_DRIFT )); then
                echo "eval-gate: Warnung: Corpus-Drift für $set_name erlaubt:" \
                    "$FP_DETAIL" >&2
            else
                printf '%-30s %s\n' "$set_name" "KORPUS-DRIFT"
                echo "eval-gate: Corpus-Fingerprint weicht ab für $set_name" \
                    "(Baseline gehört zu anderem Korpus): $FP_DETAIL" >&2
                echo "eval-gate: Vergleich verweigert;" \
                    "--allow-corpus-drift erzwingt den Metrikvergleich." >&2
                corpus_drift=1
                continue
            fi
            ;;
    esac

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
if (( contract_drift )); then
    echo "eval-gate: ROT (Report-Vertrag weicht ab: eval_file_sha256/topK/mode/" \
        "ignoreProduct/Fragezahlen/Run-Konfiguration)" >&2
    exit 2
fi
if (( corpus_drift )); then
    echo "eval-gate: ROT (Baseline gehört zu anderem Korpus oder contentSha fehlt;" \
        "--allow-corpus-drift zum Erzwingen)" >&2
    exit 2
fi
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
