#!/usr/bin/env bash
# Guard: every evaluation question set exists twice by design, once on the main
# classpath and once for tests (AGENTS.md, "Search and evaluation"). A change
# that only touches one copy silently changes the gold data of the other run.
#
# Only *.yaml sets are compared. A few support files are deliberately one-sided:
# answerability-model.properties (training defaults) and off-domain-probes.txt.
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

while IFS= read -r name; do
    count=$((count + 1))
    other="$TEST/$name"
    if [[ ! -f "$other" ]]; then
        echo "eval fixtures: $MAIN/$name has no counterpart in $TEST" >&2
        status=1
    elif ! cmp -s "$MAIN/$name" "$other"; then
        echo "eval fixtures: $name differs between $MAIN and $TEST" >&2
        status=1
    fi
done < <(find "$MAIN" -maxdepth 1 -type f -name '*.yaml' -printf '%f\n' | sort)

while IFS= read -r name; do
    if [[ ! -f "$MAIN/$name" ]]; then
        echo "eval fixtures: $TEST/$name has no counterpart in $MAIN" >&2
        status=1
    fi
done < <(find "$TEST" -maxdepth 1 -type f -name '*.yaml' -printf '%f\n' | sort)

if [[ "$status" -ne 0 ]]; then
    echo "Update both copies in the same commit." >&2
    exit 1
fi

echo "eval fixtures OK ($count yaml sets identical in both copies)"
