#!/usr/bin/env bash
# Selbsttest für scripts/answerability-gate.sh. Erzeugt synthetische Läufe unter
# ${TMPDIR:-/tmp/opencode} und prüft absolute Schwellen, Regel-Auswahl und
# Corpus-Fingerprint:
#   1. strict unter beiden Schwellen          -> Exit 0
#   2. FPR über 10 %                          -> Exit 2
#   3. TPR unter 90 %                         -> Exit 2
#   4. answerability.json fehlt               -> Exit 2
#   5. angeforderte Regel fehlt               -> Exit 2
#   6. Corpus-Drift ohne Override             -> Exit 2
#   7. Corpus-Drift mit --allow-corpus-drift  -> Exit 0
#   8. beide Legacy ohne Fingerprint          -> Exit 0
#   9. Bucket-FPR über 10 % (>= 20 Probes)    -> Exit 2
#  10. Bucket-FPR über 10 % (< 20 Probes)     -> Exit 0 (INFO)
# Schreibt nichts ins Repository.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GATE="$ROOT/scripts/answerability-gate.sh"
TMP_BASE="${TMPDIR:-/tmp/opencode}"
mkdir -p "$TMP_BASE"
WORK="$(mktemp -d "$TMP_BASE/answerability-gate-selftest.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT

# Schreibt eval-report.json (nur der Fingerprint wird gebraucht) und
# answerability.json mit frei wählbaren FPR/TPR für das strict-Gate.
write_run() {
    local dir="$1" fpr="$2" tpr="$3" documents="${4:-205}" chunks="${5:-35835}"
    mkdir -p "$dir"
    cat > "$dir/eval-report.json" <<EOF
{
  "evalFile" : "/opt/kb/src/main/resources/eval/questions-ibm.yaml",
  "recallAtK" : 0.981,
  "mrrAtK" : 0.861,
  "corpus" : {
    "documents" : $documents,
    "chunks" : $chunks,
    "sections" : 12807,
    "indexedChunks" : 35835,
    "derbyRev" : 9436,
    "indexGeneration" : 180,
    "indexUpdatedAt" : "2026-11-05T21:07:06Z",
    "schemaVersion" : 7,
    "appVersion" : "0.1.0",
    "commit" : null,
    "embeddingModel" : "multilingual-e5-base",
    "rerankModel" : "mmarco-mMiniLMv2-L12-H384-v1",
    "rerankProducts" : [ "spring-batch" ]
  }
}
EOF
    cat > "$dir/answerability.json" <<EOF
{
  "probes" : 300,
  "rejected" : 297,
  "falsePositiveRate" : $fpr,
  "positives" : 162,
  "answerable" : 146,
  "positivesWithHit" : 159,
  "answerableWithHit" : 144,
  "truePositiveRate" : $tpr,
  "calibratedThreshold" : 0.9091,
  "rules" : [
    { "rule" : "v1", "tp" : 144, "fp" : 89, "fn" : 15, "tn" : 211,
      "fpr" : 0.297, "tpr" : 0.906, "precision" : 0.618, "riskCoverageAuc" : 0.379 },
    { "rule" : "v2", "tp" : 120, "fp" : 22, "fn" : 39, "tn" : 278,
      "fpr" : 0.073, "tpr" : 0.755, "precision" : 0.845, "riskCoverageAuc" : 0.338 },
    { "rule" : "strict", "tp" : 144, "fp" : 3, "fn" : 15, "tn" : 297,
      "fpr" : $fpr, "tpr" : $tpr, "precision" : 0.980, "riskCoverageAuc" : 0.301 }
  ]
}
EOF
}

# Injiziert byProduct/byLang in einen bereits geschriebenen Lauf, um die
# per-Produkt/per-Sprache-FPR-Stratifizierung zu prüfen.
add_buckets() {
    local dir="$1" byproduct="$2" bylang="$3"
    local tmp="$dir/answerability.json.tmp"
    jq --argjson bp "$byproduct" --argjson bl "$bylang" \
        '. + {byProduct: $bp, byLang: $bl}' "$dir/answerability.json" > "$tmp"
    mv "$tmp" "$dir/answerability.json"
}

write_legacy_report() {
    local dir="$1"
    mkdir -p "$dir"
    cat > "$dir/eval-report.json" <<EOF
{
  "evalFile" : "/opt/kb/src/main/resources/eval/questions-ibm.yaml",
  "recallAtK" : 0.981,
  "mrrAtK" : 0.861
}
EOF
}

write_run "$WORK/baseline" 0.01 0.906
write_run "$WORK/run-ok" 0.01 0.906
write_run "$WORK/run-fpr" 0.11 0.906
write_run "$WORK/run-tpr" 0.01 0.89
write_run "$WORK/run-drift" 0.01 0.906 178 31000
write_run "$WORK/run-no-artifact" 0.01 0.906
rm "$WORK/run-no-artifact/answerability.json"
write_legacy_report "$WORK/run-legacy"
cp "$WORK/run-ok/answerability.json" "$WORK/run-legacy/answerability.json"
write_run "$WORK/legacy-baseline" 0.01 0.906
write_legacy_report "$WORK/legacy-baseline"

write_run "$WORK/run-bucket-ok" 0.01 0.906
add_buckets "$WORK/run-bucket-ok" \
    '{"db2":{"probes":30,"falsePositives":2,"fpr":0.0667}}' \
    '{"de":{"probes":25,"falsePositives":0,"fpr":0.0}}'
write_run "$WORK/run-bucket-red" 0.01 0.906
add_buckets "$WORK/run-bucket-red" \
    '{"db2":{"probes":30,"falsePositives":4,"fpr":0.1333}}' \
    '{"en":{"probes":40,"falsePositives":0,"fpr":0.0}}'
write_run "$WORK/run-bucket-small" 0.01 0.906
add_buckets "$WORK/run-bucket-small" \
    '{"db2":{"probes":3,"falsePositives":2,"fpr":0.6667}}' \
    '{}'

fails=0

run_case() {
    local expected="$1" label="$2" run_dir="$3" baseline="$4"
    shift 4
    local output code
    set +e
    if [[ -n "$baseline" ]]; then
        output="$("$GATE" "$run_dir" "$baseline" "$@" 2>&1)"
    else
        output="$("$GATE" "$run_dir" "$@" 2>&1)"
    fi
    code=$?
    set -e
    if [[ "$code" -eq "$expected" ]]; then
        printf 'PASS  %-34s Exit %s\n' "$label" "$code"
    else
        printf 'FAIL  %-34s Exit %s (erwartet %s)\n' "$label" "$code" "$expected"
        printf '%s\n' "$output" | sed 's/^/      /'
        fails=$((fails + 1))
    fi
}

run_case 0 "grün (strict)" "$WORK/run-ok" "$WORK/baseline"
run_case 0 "grün ohne Baseline" "$WORK/run-ok" ""
run_case 2 "FPR 11 %" "$WORK/run-fpr" "$WORK/baseline"
run_case 2 "TPR 89 %" "$WORK/run-tpr" "$WORK/baseline"
run_case 2 "answerability.json fehlt" "$WORK/run-no-artifact" "$WORK/baseline"
run_case 2 "Regel fehlt" "$WORK/run-ok" "" --rule=nope
run_case 2 "Corpus-Drift (docs 178)" "$WORK/run-drift" "$WORK/baseline"
run_case 0 "Corpus-Drift erlaubt" "$WORK/run-drift" "$WORK/baseline" --allow-corpus-drift
run_case 0 "Legacy ohne Fingerprint" "$WORK/run-legacy" "$WORK/legacy-baseline"
run_case 0 "Bucket-FPR grün" "$WORK/run-bucket-ok" "$WORK/baseline"
run_case 2 "Bucket-FPR 13 %" "$WORK/run-bucket-red" "$WORK/baseline"
run_case 0 "kleiner Bucket ignoriert" "$WORK/run-bucket-small" "$WORK/baseline"

echo
if (( fails > 0 )); then
    echo "answerability-gate-selftest: $fails Fall/Fälle fehlgeschlagen" >&2
    exit 1
fi
echo "answerability-gate-selftest: alle Fälle grün"
