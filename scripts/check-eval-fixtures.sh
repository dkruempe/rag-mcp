#!/usr/bin/env bash
# Guard: every evaluation question set exists twice by design, once on the main
# classpath and once for tests (AGENTS.md, "Search and evaluation"). A change
# that only touches one copy silently changes the gold data of the other run.
#
# All *.yaml sets are compared recursively by relative path (including nested
# directories such as eval/holdout). A few support files are deliberately
# one-sided: answerability-model.properties and off-domain-probes.txt.
#
# Usage: scripts/check-eval-fixtures.sh
set -euo pipefail

cd "$(dirname "$0")/.."

MAIN="src/main/resources/eval"
TEST="src/test/resources/eval"

for dir in "$MAIN" "$TEST"; do
    if [[ ! -d "$dir" ]]; then
        echo "eval fixtures: missing directory $dir" >&2
        exit 2
    fi
done

status=0
count=0

while IFS= read -r rel; do
    count=$((count + 1))
    other="$TEST/$rel"
    if [[ ! -f "$other" ]]; then
        echo "eval fixtures: $MAIN/$rel has no counterpart in $TEST" >&2
        status=1
    elif ! cmp -s "$MAIN/$rel" "$other"; then
        echo "eval fixtures: $rel differs between $MAIN and $TEST" >&2
        status=1
    fi
done < <(find "$MAIN" -type f -name '*.yaml' -printf '%P\n' | sort)

while IFS= read -r rel; do
    if [[ ! -f "$MAIN/$rel" ]]; then
        echo "eval fixtures: $TEST/$rel has no counterpart in $MAIN" >&2
        status=1
    fi
done < <(find "$TEST" -type f -name '*.yaml' -printf '%P\n' | sort)

if [[ "$status" -ne 0 ]]; then
    echo "Update both copies in the same commit." >&2
    exit 1
fi

echo "eval fixtures OK ($count yaml sets identical in both copies)"
