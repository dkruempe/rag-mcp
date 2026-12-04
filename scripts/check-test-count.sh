#!/usr/bin/env bash
# Guard: the test count in README.md and AGENTS.md must match the Surefire
# reports of the current build. docs/README.md declares the README number as
# authoritative, so a change in the suite has to update both files.
#
# Usage: scripts/check-test-count.sh [reports-dir]
# Default reports dir: target/surefire-reports
set -euo pipefail

cd "$(dirname "$0")/.."

REPORTS="${1:-target/surefire-reports}"

if [[ ! -d "$REPORTS" ]]; then
    echo "test count: no reports in $REPORTS; run 'mvn test' first" >&2
    exit 2
fi

total="$(awk -F'[ ,]+' '/^Tests run:/ { sum += $3 } END { print sum + 0 }' \
    "$REPORTS"/*.txt 2>/dev/null || echo 0)"

if [[ "$total" -eq 0 ]]; then
    echo "test count: no Surefire results in $REPORTS" >&2
    exit 2
fi

readme="$(grep -oE '[0-9]+ tests, in-memory Derby' README.md | grep -oE '^[0-9]+' || true)"
agents="$(grep -oE 'currently [0-9]+ tests' AGENTS.md | grep -oE '[0-9]+' || true)"

status=0
if [[ "$readme" != "$total" ]]; then
    echo "test count: README.md says '${readme:-nothing}', Surefire ran $total" >&2
    status=1
fi
if [[ "$agents" != "$total" ]]; then
    echo "test count: AGENTS.md says '${agents:-nothing}', Surefire ran $total" >&2
    status=1
fi

if [[ "$status" -ne 0 ]]; then
    echo "Update the number in README.md and AGENTS.md (both are checked)." >&2
    exit 1
fi

echo "test count OK ($total tests; README.md and AGENTS.md agree)"
