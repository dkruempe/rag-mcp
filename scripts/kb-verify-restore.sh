#!/usr/bin/env bash
# Restore drill: restores a backup into a throwaway home, checks it with
# `kb status` and (by default) rebuilds Lucene from the restored database.
# Real data is never touched; the temporary home is removed on exit.
#
# Supports the full bundle produced by `--kb.mode=backup` (manifest.json,
# database/, raw/) and the legacy DB-only directory layout.
#
# Usage:
#   scripts/kb-verify-restore.sh <backup-dir-or-zip>
#
# Environment:
#   KB_JAR            path to the built jar (default: <repo>/target/kb.jar)
#   KB_DRILL_REBUILD  true (default) rebuilds Lucene and requires READY; false
#                     only checks that the database is readable.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAR="${KB_JAR:-$ROOT/target/kb.jar}"
REBUILD="${KB_DRILL_REBUILD:-true}"
BACKUP="${1:-}"

info() { echo "kb-restore: $*"; }
fail() { echo "kb-restore: ERROR: $*" >&2; exit 1; }

[[ -n "$BACKUP" ]] || fail "usage: scripts/kb-verify-restore.sh <backup-dir-or-zip>"
[[ -e "$BACKUP" ]] || fail "backup not found: $BACKUP"
[[ -f "$JAR" ]] || fail "kb.jar not found at $JAR; run 'mvn package' or set KB_JAR."

RESTORE_HOME="$(mktemp -d "${TMPDIR:-/tmp}/kb-restore-drill.XXXXXX")"
cleanup() {
    rm -rf "$RESTORE_HOME"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

run_kb() {
    java -jar "$JAR" --kb.home="$RESTORE_HOME" "$@"
}

if [[ -f "$BACKUP/manifest.json" ]] || [[ -f "$BACKUP" && "$BACKUP" == *.zip ]]; then
    info "restoring $BACKUP into $RESTORE_HOME"
    if ! run_kb --kb.mode=restore --kb.restore-from="$BACKUP"; then
        fail "restore failed; the bundle is not usable."
    fi
    if [[ "$BACKUP" == *.zip ]]; then
        DB_PRODUCT="$(unzip -p "$BACKUP" manifest.json 2>/dev/null \
            | sed -n 's/.*"dbProduct"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' \
            | head -n1)"
    else
        DB_PRODUCT="$(sed -n 's/.*"dbProduct"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' \
            "$BACKUP/manifest.json" 2>/dev/null | head -n1)"
    fi
    if [[ "$DB_PRODUCT" == "h2" ]]; then
        export KB_DB_URL="jdbc:h2:file:$RESTORE_HOME/h2/kb;AUTO_SERVER=TRUE"
        info "restored H2 database; KB_DB_URL=$KB_DB_URL"
    fi
else
    # Legacy DB-only backup: copy the Derby directory into a fresh home.
    if [[ -f "$BACKUP/service.properties" ]]; then
        DB_BACKUP="$BACKUP"
    elif [[ -f "$BACKUP/kb/service.properties" ]]; then
        DB_BACKUP="$BACKUP/kb"
    else
        fail "not a backup bundle: no manifest.json and no Derby database under $BACKUP"
    fi
    [[ -d "$DB_BACKUP/seg0" ]] || fail "backup is incomplete: $DB_BACKUP/seg0 is missing."
    mkdir -p "$RESTORE_HOME/derby"
    cp -a "$DB_BACKUP" "$RESTORE_HOME/derby/kb"
    rm -f "$RESTORE_HOME/derby/kb/db.lck"
    info "restored legacy Derby backup (no raw originals)"
fi

STATUS_LOG="$RESTORE_HOME/status.log"
info "checking the restored home"
status_code=0
run_kb --kb.mode=status >"$STATUS_LOG" 2>&1 || status_code=$?
cat "$STATUS_LOG"

if [[ "$status_code" -eq 2 ]]; then
    fail "restore is not readable (status exit 2); rerun with 'bash -x' for details."
fi
grep -Eq "(derby|h2|database): up" "$STATUS_LOG" \
    || fail "restored database did not report 'up' (expected derby/h2/database)."
documents="$(sed -n 's/^  documents: //p' "$STATUS_LOG" | head -n1)"
chunks="$(sed -n 's/^  chunks: //p' "$STATUS_LOG" | head -n1)"
info "database readable (documents=${documents:-unknown}, chunks=${chunks:-unknown})"
if [[ "${documents:-0}" == "0" ]]; then
    info "WARNING: backup contains no documents; a non-empty restore is not proven."
fi

if [[ "$REBUILD" != "true" ]]; then
    info "KB_DRILL_REBUILD=false: skipping Lucene rebuild; drill passed for database readability."
    exit 0
fi

REBUILD_LOG="$RESTORE_HOME/rebuild.log"
info "rebuilding Lucene from the restored database"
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
