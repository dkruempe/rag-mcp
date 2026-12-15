#!/usr/bin/env bash
# Deduplicate simulation on an isolated copy. Never touches the source home.
#
#   scripts/dedupe-simulate.sh <source-home> <target-home> [--eval-file=<set>]
#
# The source home is only read. The script:
#   1. copies derby/, models/ and eval/ to <target-home> (refuses an existing target);
#   2. rebuilds the copy's Lucene index and measures the baseline eval;
#   3. writes the duplicate review plan on the copy;
#   4. marks every DROP/DISABLE document DISABLED in the copy's Derby;
#   5. deletes the copy's Lucene directory and rebuilds it again;
#   6. measures the same eval set and prints both metric lines.
#
# Nothing is deleted from the source; pass a verified backup copy as source for
# a production-shaped run. The retention/cleanup decision stays manual.
set -euo pipefail

usage() {
  sed -n '2,18p' "$0" | sed 's/^# \{0,1\}//'
}

if [[ $# -lt 2 ]]; then
  usage
  exit 2
fi

SOURCE="$1"
TARGET="$2"
shift 2
EVAL_FILE="src/main/resources/eval/questions-unscoped.yaml"
for arg in "$@"; do
  case "$arg" in
    --eval-file=*) EVAL_FILE="${arg#*=}" ;;
    -h|--help) usage; exit 0 ;;
    *) echo "unknown argument: $arg" >&2; usage; exit 2 ;;
  esac
done

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR="$ROOT/target/kb.jar"
if [[ ! -f "$JAR" ]]; then
  echo "missing $JAR: run mvn -B -ntp -DskipTests package first" >&2
  exit 2
fi
if [[ ! -d "$SOURCE/derby" ]]; then
  echo "source has no derby/: $SOURCE" >&2
  exit 2
fi
if [[ -s "$SOURCE/.kb.lock" ]]; then
  pid="$(cat "$SOURCE/.kb.lock" 2>/dev/null || true)"
  if [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null; then
    echo "source is locked by a running process (pid $pid); stop it first" >&2
    exit 2
  fi
fi
if [[ -e "$TARGET" ]]; then
  echo "target already exists: $TARGET (refusing to overwrite)" >&2
  exit 2
fi
if [[ "$(realpath -m "$SOURCE")" == "$(realpath -m "$TARGET")" ]]; then
  echo "source and target must differ" >&2
  exit 2
fi

echo "copying $SOURCE -> $TARGET (derby, models, eval)"
mkdir -p "$TARGET"
cp -a "$SOURCE/derby" "$TARGET/derby"
[[ -d "$SOURCE/models" ]] && cp -a "$SOURCE/models" "$TARGET/models"
[[ -d "$SOURCE/eval" ]] && cp -a "$SOURCE/eval" "$TARGET/eval"

cd "$ROOT"
echo "rebuilding the copy's index"
KB_HOME="$TARGET" java -jar "$JAR" --kb.mode=rebuild-index 2>&1 | tail -5

echo "measuring baseline on the copy"
KB_HOME="$TARGET" java -jar "$JAR" --kb.mode=eval --kb.eval.file="$EVAL_FILE" \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 --kb.eval.ignore-product=true \
  --kb.eval.output-dir="$TARGET/eval/before" > "$TARGET/eval/before.log" 2>&1
grep -E 'Eval \(hybrid\):' "$TARGET/eval/before.log" | tail -1

echo "writing duplicate review plan on the copy"
KB_HOME="$TARGET" java -jar "$JAR" --kb.mode=duplicate-report >/dev/null
REPORT="$TARGET/eval/duplicate-report.md"
ids="$(awk -F'|' '/^\| [0-9]+ \|/ && ($0 ~ / DISABLE *\|$/ || $0 ~ / DROP *\|$/) {gsub(/ /,"",$2); print $2}' "$REPORT" | paste -sd, -)"
if [[ -z "$ids" ]]; then
  echo "no DROP/DISABLE documents; nothing to simulate"
  exit 0
fi
echo "disabling document ids: $ids"

CP="$HOME/.m2/repository/org/apache/derby/derby/10.17.1.0/derby-10.17.1.0.jar"
CP="$CP:$HOME/.m2/repository/org/apache/derby/derbytools/10.17.1.0/derbytools-10.17.1.0.jar"
CP="$CP:$HOME/.m2/repository/org/apache/derby/derbyshared/10.17.1.0/derbyshared-10.17.1.0.jar"
SQL="$TARGET/eval/disable.sql"
cat > "$SQL" <<SQL
connect 'jdbc:derby:$TARGET/derby/kb';
set schema SA;
UPDATE document SET status = 'DISABLED' WHERE id IN ($ids);
select count(*) as disabled_documents from document where status = 'DISABLED';
SQL
java -cp "$CP" org.apache.derby.tools.ij "$SQL"

rm -rf "$TARGET/lucene"
echo "rebuilding the copy's index after disabling the documents"
KB_HOME="$TARGET" java -jar "$JAR" --kb.mode=rebuild-index 2>&1 | tail -5

echo "measuring after the change"
KB_HOME="$TARGET" java -jar "$JAR" --kb.mode=eval --kb.eval.file="$EVAL_FILE" \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 --kb.eval.ignore-product=true \
  --kb.eval.output-dir="$TARGET/eval/after" > "$TARGET/eval/after.log" 2>&1
grep -E 'Eval \(hybrid\):' "$TARGET/eval/after.log" | tail -1

echo
echo "before: $(grep -E 'Eval \(hybrid\):' "$TARGET/eval/before.log" | tail -1)"
echo "after:  $(grep -E 'Eval \(hybrid\):' "$TARGET/eval/after.log" | tail -1)"
echo "review plan: $REPORT"
