#!/usr/bin/env bash
# Selbsttest für scripts/eval-gate.sh. Erzeugt synthetische Reports unter
# ${TMPDIR:-/tmp/opencode} und prüft die Zuordnung über Eval-Datei + Corpus-
# Fingerprint + Report-Vertrag + Run-Konfiguration:
#   1. identische Reports                    -> Exit 0
#   2. MRR fällt um 0.03                     -> Exit 1
#   3. Report fehlt                          -> Exit 2
#   4. gleicher Eval-File, anderer Corpus    -> Exit 2
#   5. Corpus-Drift mit --allow-corpus-drift -> Exit 0
#   6. Fingerprint nur im Lauf, nicht in der Baseline -> Exit 2
#   7. beide Legacy ohne Fingerprint         -> Exit 0
#   8. eval_file_sha256 weicht ab            -> Exit 2
#   9. topK weicht ab                        -> Exit 2
#  10. mode weicht ab                        -> Exit 2
#  11. ignoreProduct weicht ab               -> Exit 2
#  12. nur contentSha weicht ab              -> Exit 2
#  13. contentSha-Drift mit --allow-corpus-drift -> Exit 0
#  14. runConfig.configHash weicht ab        -> Exit 2
#  15. runConfig.split weicht ab             -> Exit 2
# Schreibt nichts ins Repository.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GATE="$ROOT/scripts/eval-gate.sh"
TMP_BASE="${TMPDIR:-/tmp/opencode}"
mkdir -p "$TMP_BASE"
WORK="$(mktemp -d "$TMP_BASE/eval-gate-selftest.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT

DEFAULT_SHA="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
DEFAULT_EVAL_SHA="1111111111111111111111111111111111111111111111111111111111111111"
DEFAULT_CONFIG="cfg-default"

write_report() {
    local file="$1" recall="$2" mrr="$3"
    local documents="${4:-205}" chunks="${5:-35837}"
    local content_sha="${6:-$DEFAULT_SHA}" topk="${7:-10}" mode="${8:-hybrid}"
    local ignore="${9:-false}" eval_sha="${10:-$DEFAULT_EVAL_SHA}"
    local config_hash="${11:-$DEFAULT_CONFIG}" split="${12:-off}"
    mkdir -p "$(dirname "$file")"
    cat > "$file" <<EOF
{
  "evalFile" : "/opt/kb/src/main/resources/eval/questions-ibm.yaml",
  "eval_file_sha256" : "$eval_sha",
  "topK" : $topk,
  "mode" : "$mode",
  "ignoreProduct" : $ignore,
  "totalQuestions" : 10,
  "validQuestions" : 10,
  "invalidQuestions" : 0,
  "recallAtK" : $recall,
  "mrrAtK" : $mrr,
  "corpus_content_sha256" : "$content_sha",
  "corpus_fingerprint" : "$chunks:$documents:42:$content_sha",
  "corpus" : {
    "documents" : $documents,
    "chunks" : $chunks,
    "sections" : 9123,
    "indexedChunks" : 35800,
    "derbyRev" : 42,
    "indexGeneration" : 7,
    "indexUpdatedAt" : "2026-11-01T12:00:00Z",
    "schemaVersion" : 5,
    "appVersion" : "0.1.0",
    "commit" : "abc1234",
    "embeddingModel" : "multilingual-e5-base",
    "rerankModel" : "mmarco-mMiniLMv2-L12-H384-v1",
    "rerankProducts" : [ "spring-batch" ],
    "contentSha" : "$content_sha"
  },
  "runConfig" : {
    "split" : "$split",
    "splitSeed" : 42,
    "productFilter" : null,
    "questionsBefore" : 10,
    "questionsAfter" : 10,
    "selectedQuestionIdsHash" : "ids-default",
    "configHash" : "$config_hash",
    "flags" : { }
  }
}
EOF
}

write_legacy_report() {
    local file="$1" recall="$2" mrr="$3"
    mkdir -p "$(dirname "$file")"
    cat > "$file" <<EOF
{
  "evalFile" : "/opt/kb/src/main/resources/eval/questions-ibm.yaml",
  "recallAtK" : $recall,
  "mrrAtK" : $mrr
}
EOF
}

write_report "$WORK/baseline/ibm/eval-report.json" 0.950 0.800
write_report "$WORK/run-ok/ibm/eval-report.json" 0.950 0.800
write_report "$WORK/run-mrr/ibm/eval-report.json" 0.950 0.770
write_report "$WORK/run-drift/ibm/eval-report.json" 0.950 0.800 178 31000
write_report "$WORK/run-content-drift/ibm/eval-report.json" 0.950 0.800 \
    205 35837 bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb
write_report "$WORK/run-eval-sha/ibm/eval-report.json" 0.950 0.800 \
    205 35837 "$DEFAULT_SHA" 10 hybrid false \
    2222222222222222222222222222222222222222222222222222222222222222
write_report "$WORK/run-topk/ibm/eval-report.json" 0.950 0.800 \
    205 35837 "$DEFAULT_SHA" 5
write_report "$WORK/run-mode/ibm/eval-report.json" 0.950 0.800 \
    205 35837 "$DEFAULT_SHA" 10 keyword
write_report "$WORK/run-ignore/ibm/eval-report.json" 0.950 0.800 \
    205 35837 "$DEFAULT_SHA" 10 hybrid true
write_report "$WORK/run-config/ibm/eval-report.json" 0.950 0.800 \
    205 35837 "$DEFAULT_SHA" 10 hybrid false "$DEFAULT_EVAL_SHA" cfg-other
write_report "$WORK/run-split/ibm/eval-report.json" 0.950 0.800 \
    205 35837 "$DEFAULT_SHA" 10 hybrid false "$DEFAULT_EVAL_SHA" \
    "$DEFAULT_CONFIG" tune
write_legacy_report "$WORK/run-no-fingerprint/ibm/eval-report.json" 0.950 0.800
write_legacy_report "$WORK/run-legacy/ibm/eval-report.json" 0.950 0.800
write_legacy_report "$WORK/legacy-baseline/ibm/eval-report.json" 0.950 0.800
mkdir -p "$WORK/run-missing/ibm"

fails=0

run_case() {
    local expected="$1" label="$2" run_dir="$3" baseline="$4"
    shift 4
    local output code
    set +e
    output="$("$GATE" "$run_dir" "$baseline" "$@" 2>&1)"
    code=$?
    set -e
    if [[ "$code" -eq "$expected" ]]; then
        printf 'PASS  %-36s Exit %s\n' "$label" "$code"
    else
        printf 'FAIL  %-36s Exit %s (erwartet %s)\n' "$label" "$code" "$expected"
        printf '%s\n' "$output" | sed 's/^/      /'
        fails=$((fails + 1))
    fi
}

run_case 0 "grün (identisch)" "$WORK/run-ok" "$WORK/baseline"
run_case 1 "MRR -0.03" "$WORK/run-mrr" "$WORK/baseline"
run_case 2 "fehlender Report" "$WORK/run-missing" "$WORK/baseline"
run_case 2 "Corpus-Drift (docs 178)" "$WORK/run-drift" "$WORK/baseline"
run_case 0 "Corpus-Drift erlaubt" "$WORK/run-drift" "$WORK/baseline" --allow-corpus-drift
run_case 2 "Fingerprint fehlt im Lauf" "$WORK/run-no-fingerprint" "$WORK/baseline"
run_case 0 "Legacy ohne Fingerprint" "$WORK/run-legacy" "$WORK/legacy-baseline"
run_case 2 "eval_file_sha256 weicht ab" "$WORK/run-eval-sha" "$WORK/baseline"
run_case 2 "topK weicht ab" "$WORK/run-topk" "$WORK/baseline"
run_case 2 "mode weicht ab" "$WORK/run-mode" "$WORK/baseline"
run_case 2 "ignoreProduct weicht ab" "$WORK/run-ignore" "$WORK/baseline"
run_case 2 "nur contentSha weicht ab" "$WORK/run-content-drift" "$WORK/baseline"
run_case 0 "contentSha-Drift erlaubt" "$WORK/run-content-drift" "$WORK/baseline" --allow-corpus-drift
run_case 2 "configHash weicht ab" "$WORK/run-config" "$WORK/baseline"
run_case 2 "split weicht ab" "$WORK/run-split" "$WORK/baseline"

echo
if (( fails > 0 )); then
    echo "eval-gate-selftest: $fails Fall/Fälle fehlgeschlagen" >&2
    exit 1
fi
echo "eval-gate-selftest: alle Fälle grün"
