#!/usr/bin/env bash
# Full local reload after parser/chunking/corpus changes, followed by the five
# eval sets. Run from the repository root with serve stopped.
#
# Usage:
#   scripts/reload-and-eval.sh
#   KB_HOME=/path/to/data scripts/reload-and-eval.sh
#
# The script refuses to run if another kb process holds the home lock (Derby and
# Lucene have one writer). It does not start/stop Docker; do that outside.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HOME_DIR="${KB_HOME:-$ROOT/data}"
JAR="${KB_JAR:-$ROOT/target/kb.jar}"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
EVAL_ROOT="$HOME_DIR/eval/reload-$STAMP"
LOG_DIR="$HOME_DIR/logs"
LOG="$LOG_DIR/reload-$STAMP.log"
COMMIT="$(git -C "$ROOT" rev-parse --short HEAD 2>/dev/null || echo unknown)"

mkdir -p "$LOG_DIR" "$EVAL_ROOT"
exec > >(tee -a "$LOG") 2>&1

echo "reload: home=$HOME_DIR commit=$COMMIT"
echo "reload: log=$LOG"
echo "reload: eval=$EVAL_ROOT"

if [[ ! -f "$JAR" ]]; then
    echo "reload: missing $JAR; run mvn package first" >&2
    exit 1
fi

if [[ -f "$HOME_DIR/instance.json" ]]; then
    PID="$(sed -n 's/.*"pid"[[:space:]]*:[[:space:]]*\([0-9]*\).*/\1/p' "$HOME_DIR/instance.json" | head -1)"
    if [[ -n "$PID" ]] && kill -0 "$PID" 2>/dev/null; then
        echo "reload: kb process $PID is still running for $HOME_DIR; stop serve first" >&2
        exit 1
    fi
fi

echo "reload: downloading public IBM manuals into $HOME_DIR/ibm"
KB_HOME="$HOME_DIR" "$ROOT/scripts/download-ibm-manuals.sh" all

echo "reload: full rescan"
java -Xms512m -Xmx3g -XX:+UseG1GC -jar "$JAR" \
    --kb.home="$HOME_DIR" \
    --kb.mode=batch \
    --kb.full-rescan=true \
    --kb.ingest.max-parallel-fetches=2 \
    --kb.embedding.threads=2 \
    --kb.embedding.batch-size=8

echo "reload: status"
java -jar "$JAR" --kb.home="$HOME_DIR" --kb.mode=doctor | tee "$EVAL_ROOT/doctor.txt"

run_eval() {
    local name="$1" file="$2"
    echo "reload: eval $name ($file)"
    java -Xms512m -Xmx3g -jar "$JAR" \
        --kb.home="$HOME_DIR" \
        --kb.mode=eval \
        --kb.eval.file="$file" \
        --kb.eval.mode=hybrid \
        --kb.eval.top-k=10 \
        --kb.eval.diagnostics=true \
        --kb.eval.output-dir="$EVAL_ROOT/$name"
}

run_eval ibm "$ROOT/src/main/resources/eval/questions-ibm.yaml"
run_eval spring "$ROOT/src/main/resources/eval/questions.yaml"
run_eval spring-batch "$ROOT/src/main/resources/eval/questions-spring-batch.yaml"
run_eval chunking "$ROOT/src/test/resources/eval/questions-ibm-chunking.yaml"
run_eval de-freeform "$ROOT/src/main/resources/eval/questions-de-freeform.yaml"

cat > "$EVAL_ROOT/README.md" <<EOF
# Reload $STAMP

- Commit: \`$COMMIT\`
- Home: \`$HOME_DIR\`
- Log: \`$LOG\`

## Reports

- IBM 162: [ibm/eval-report.md](ibm/eval-report.md)
- Spring: [spring/eval-report.md](spring/eval-report.md)
- Spring Batch: [spring-batch/eval-report.md](spring-batch/eval-report.md)
- Chunking: [chunking/eval-report.md](chunking/eval-report.md)
- Deutsch free-form: [de-freeform/eval-report.md](de-freeform/eval-report.md)
- Doctor: [doctor.txt](doctor.txt)

These are local reports; \`data/\` is gitignored. Copy stable values into
\`docs/SEARCH.md\` when they change the documented baseline.
EOF

echo "reload: done"
echo "reload: reports under $EVAL_ROOT"
