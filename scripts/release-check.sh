#!/usr/bin/env bash
# Release gate for the host. Unit tests always run; the eval gate runs only
# when KB_RELEASE_EVAL=1, because it needs a stopped serve process.
#
# Usage:
#   scripts/release-check.sh
#   KB_RELEASE_EVAL=1 scripts/release-check.sh
#   KB_EVAL_BASELINE=data/eval/my-baseline KB_RELEASE_EVAL=1 scripts/release-check.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HOME_DIR="${KB_HOME:-$ROOT/data}"
BASELINE="${KB_EVAL_BASELINE:-$HOME_DIR/eval/baseline-search-quality-2026-11-01}"

echo "release-check: unit tests"
mvn -B -ntp test

if [[ "${KB_RELEASE_EVAL:-0}" != "1" ]]; then
    echo "release-check: eval skipped (set KB_RELEASE_EVAL=1 after stopping serve)"
    exit 0
fi

if [[ -f "$HOME_DIR/instance.json" ]]; then
    PID="$(sed -n 's/.*"pid"[[:space:]]*:[[:space:]]*\([0-9]*\).*/\1/p' "$HOME_DIR/instance.json" | head -1)"
    if [[ -n "$PID" ]] && kill -0 "$PID" 2>/dev/null; then
        echo "release-check: kb process $PID still holds $HOME_DIR; stop serve first" >&2
        exit 2
    fi
fi

if [[ ! -d "$BASELINE" ]]; then
    echo "release-check: baseline $BASELINE missing; run one reload and copy it" >&2
    exit 2
fi

echo "release-check: reload + eval"
"$ROOT/scripts/reload-and-eval.sh"

STAMP="$(find "$HOME_DIR/eval" -maxdepth 1 -type d -name 'reload-*' \
    -printf '%T@ %p\n' | sort -nr | head -1 | cut -d' ' -f2-)"
if [[ -z "$STAMP" ]]; then
    echo "release-check: no reload report found" >&2
    exit 2
fi

echo "release-check: eval gate against $BASELINE"
"$ROOT/scripts/eval-gate.sh" "$STAMP" "$BASELINE"
