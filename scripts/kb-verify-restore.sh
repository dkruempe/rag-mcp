#!/usr/bin/env bash
# Restore drill: copies a Derby backup into a throwaway home, checks it with
# `kb status` and (by default) rebuilds Lucene from the restored Derby database.
# Real data is never touched; the temporary home is removed on exit.
#
# Usage:
#   scripts/kb-verify-restore.sh <backup-dir>
#
# Environment:
#   KB_JAR            path to the built jar (default: <repo>/target/kb.jar)
#   KB_DRILL_REBUILD  true (default) rebuilds Lucene and requires READY; false
#                     only checks that Derby is readable (DEGRADED is expected).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAR="${KB_JAR:-$ROOT/target/kb.jar}"
REBUILD="${KB_DRILL_REBUILD:-true}"
BACKUP="${1:-}"

info() { echo "kb-restore: $*"; }
fail() { echo "kb-restore: ERROR: $*" >&2; exit 1; }

[[ -n "$BACKUP" ]] || fail "usage: scripts/kb-verify-restore.sh <backup-dir>"
[[ -d "$BACKUP" ]] || fail "backup directory not found: $BACKUP"
[[ -f "$JAR" ]] || fail "kb.jar not found at $JAR; run 'mvn package' or set KB_JAR."

if [[ -f "$BACKUP/service.properties" ]]; then
    DB_BACKUP="$BACKUP"
elif [[ -f "$BACKUP/kb/service.properties" ]]; then
    DB_BACKUP="$BACKUP/kb"
else
    fail "no Derby database under $BACKUP (expected <dir>/kb/service.properties)."
fi
[[ -d "$DB_BACKUP/seg0" ]] || fail "backup is incomplete: $DB_BACKUP/seg0 is missing."

RESTORE_HOME="$(mktemp -d "${TMPDIR:-/tmp}/kb-restore-drill.XXXXXX")"
cleanup() {
    rm -rf "$RESTORE_HOME"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

mkdir -p "$RESTORE_HOME/derby"
cp -a "$DB_BACKUP" "$RESTORE_HOME/derby/kb"
rm -f "$RESTORE_HOME/derby/kb/db.lck"

run_kb() {
    java -jar "$JAR" --kb.home="$RESTORE_HOME" "$@"
}

STATUS_LOG="$RESTORE_HOME/status.log"
info "checking restored Derby in $RESTORE_HOME"
status_code=0
run_kb --kb.mode=status >"$STATUS_LOG" 2>&1 || status_code=$?
cat "$STATUS_LOG"

if [[ "$status_code" -eq 2 ]]; then
    fail "restore is not readable (status exit 2); rerun with 'bash -x' for details."
fi
grep -q "derby: up" "$STATUS_LOG" || fail "restored Derby did not report 'derby: up'."
documents="$(sed -n 's/^  documents: //p' "$STATUS_LOG" | head -n1)"
chunks="$(sed -n 's/^  chunks: //p' "$STATUS_LOG" | head -n1)"
info "Derby readable (documents=${documents:-unknown}, chunks=${chunks:-unknown})"
if [[ "${documents:-0}" == "0" ]]; then
    info "WARNING: backup contains no documents; a non-empty restore is not proven."
fi

if [[ "$REBUILD" != "true" ]]; then
    info "KB_DRILL_REBUILD=false: skipping Lucene rebuild; drill passed for Derby readability."
    exit 0
fi

REBUILD_LOG="$RESTORE_HOME/rebuild.log"
info "rebuilding Lucene from restored Derby"
if ! run_kb --kb.mode=rebuild-index >"$REBUILD_LOG" 2>&1; then
    tail -n 40 "$REBUILD_LOG" >&2 || true
    fail "index rebuild from the restored database failed."
fi
tail -n 5 "$REBUILD_LOG" || true

FINAL_LOG="$RESTORE_HOME/final-status.log"
final_code=0
run_kb --kb.mode=status >"$FINAL_LOG" 2>&1 || final_code=$?
cat "$FINAL_LOG"
if [[ "$final_code" -ne 0 ]]; then
    run_kb --kb.mode=doctor >&2 2>&1 || true
    fail "restored database is not READY after rebuild-index (exit $final_code)."
fi

info "restore drill OK: backup is readable and READY after rebuild-index."
