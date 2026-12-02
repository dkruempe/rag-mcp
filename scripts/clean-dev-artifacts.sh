#!/usr/bin/env bash
# Remove local crash and test artifacts from the repository root.
#
# Usage:
#   scripts/clean-dev-artifacts.sh
#   KB_HOME=/path/to/data scripts/clean-dev-artifacts.sh
#
# Deletes hs_err_pid*.log and a root-level derby.log. Never touches target/,
# data/, raw/, logs/ or the Derby database itself. The script refuses to run
# while a kb.jar process (serve/stdio, or the default serve mode) is alive: that
# JVM may still be writing these files and holds the KB_HOME lock.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
KB_HOME="${KB_HOME:-$ROOT/data}"

info() { echo "clean-dev-artifacts: $*"; }
fail() { echo "clean-dev-artifacts: ERROR: $*" >&2; exit 1; }

# instance.json exists only while serve/stdio runs and is removed on shutdown.
if [[ -f "$KB_HOME/instance.json" ]]; then
    pid="$(sed -n 's/.*"pid"[[:space:]]*:[[:space:]]*\([0-9][0-9]*\).*/\1/p' \
        "$KB_HOME/instance.json" | head -n1)"
    if [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null; then
        fail "kb is running (pid $pid, $KB_HOME/instance.json); stop serve before cleaning."
    fi
fi

# Fallback for a serve started outside this KB_HOME. One-shot CLI modes are
# excluded; default mode is serve, so an argument list without --kb.mode= counts.
running_pids() {
    ps -eo pid=,args= 2>/dev/null | awk '
        /java/ && /kb\.jar/ {
            if ($0 ~ /--kb\.mode=(batch|rebuild-index|eval|preflight|preview|status|doctor|backup|export|retry-failed|init|connect|probe)([ =]|$)/) {
                next
            }
            print $1
        }'
}

pids="$(running_pids | tr '\n' ' ' | sed 's/[[:space:]]*$//')"
if [[ -n "$pids" ]]; then
    fail "kb.jar process(es) still alive: $pids; stop serve/stdio first."
fi

shopt -s nullglob
files=("$ROOT"/hs_err_pid*.log "$ROOT/derby.log")
if (( ${#files[@]} == 0 )); then
    info "nothing to delete under $ROOT"
    exit 0
fi

for file in "${files[@]}"; do
    size="$(du -h "$file" | cut -f1)"
    rm -f -- "$file"
    info "removed ${file#"$ROOT"/} ($size)"
done
info "done: ${#files[@]} file(s) removed"
