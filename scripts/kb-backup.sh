#!/usr/bin/env bash
# Offline-consistent Derby backup for the local knowledge base.
#
# Usage:
#   scripts/kb-backup.sh [target-dir]
#
# Environment:
#   KB_HOME         kb home directory (default: <repo>/data)
#   KB_JAR          path to the built jar (default: <repo>/target/kb.jar)
#   KB_BACKUP_ROOT  base for the generated target (default: $KB_HOME/backup)
#
# The daemon must be stopped: Embedded Derby allows only one process per database.
# Lucene is intentionally not backed up; rebuild it from Derby after a restore.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAR="${KB_JAR:-$ROOT/target/kb.jar}"
KB_HOME="${KB_HOME:-$ROOT/data}"
BACKUP_ROOT="${KB_BACKUP_ROOT:-$KB_HOME/backup}"
TARGET="${1:-$BACKUP_ROOT/kb-$(date -u +%Y-%m-%dT%H%M%SZ)}"
DB_DIR="$KB_HOME/derby/kb"

info() { echo "kb-backup: $*"; }
fail() { echo "kb-backup: ERROR: $*" >&2; exit 1; }

[[ -f "$JAR" ]] || fail "kb.jar not found at $JAR; run 'mvn package' or set KB_JAR."
[[ -f "$DB_DIR/service.properties" ]] \
    || fail "no Derby database at $DB_DIR; check KB_HOME (backup supports the default layout only)."

# instance.json exists while a kb process runs and is removed by its shutdown hook.
if [[ -f "$KB_HOME/instance.json" ]]; then
    pid="$(sed -n 's/.*"pid"[[:space:]]*:[[:space:]]*\([0-9][0-9]*\).*/\1/p' \
        "$KB_HOME/instance.json" | head -n1)"
    if [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null; then
        fail "kb is running (pid $pid, $KB_HOME/instance.json); stop it before backup."
    fi
fi

if [[ -e "$TARGET" ]]; then
    fail "backup target already exists: $TARGET"
fi
mkdir -p "$(dirname "$TARGET")"

info "backing up $DB_DIR -> $TARGET"
if ! java -jar "$JAR" --kb.home="$KB_HOME" --kb.mode=backup --kb.backup-dir="$TARGET"; then
    fail "backup command failed; partial output may remain in $TARGET for inspection."
fi

# Derby writes the database into a subdirectory named after the database ("kb").
if [[ -f "$TARGET/service.properties" ]]; then
    DB_BACKUP="$TARGET"
elif [[ -f "$TARGET/kb/service.properties" ]]; then
    DB_BACKUP="$TARGET/kb"
else
    fail "backup finished but no Derby database was found under $TARGET."
fi
[[ -d "$DB_BACKUP/seg0" ]] || fail "backup is incomplete: $DB_BACKUP/seg0 is missing."

info "backup OK: $DB_BACKUP ($(du -sh "$DB_BACKUP" | cut -f1))"
info "verify with: scripts/kb-verify-restore.sh $TARGET"
