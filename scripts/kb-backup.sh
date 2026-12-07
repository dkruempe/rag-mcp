#!/usr/bin/env bash
# Full backup: Derby/H2 database plus raw originals, with a checksum manifest.
#
# Usage:
#   scripts/kb-backup.sh [target-dir]
#
# Environment:
#   KB_HOME         kb home directory (default: <repo>/data)
#   KB_JAR          path to the built jar (default: <repo>/target/kb.jar)
#   KB_BACKUP_ROOT  base for the generated target (default: $KB_HOME/backup)
#
# Stop the daemon first: the backup mode takes the instance lock. Lucene is
# intentionally not backed up; rebuild it from Derby after a restore. The
# bundle contains what a restore cannot reconstruct: the database and raw/.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAR="${KB_JAR:-$ROOT/target/kb.jar}"
KB_HOME="${KB_HOME:-$ROOT/data}"
BACKUP_ROOT="${KB_BACKUP_ROOT:-$KB_HOME/backup}"
TARGET="${1:-$BACKUP_ROOT/kb-$(date -u +%Y-%m-%dT%H%M%SZ)}"

info() { echo "kb-backup: $*"; }
fail() { echo "kb-backup: ERROR: $*" >&2; exit 1; }

[[ -f "$JAR" ]] || fail "kb.jar not found at $JAR; run 'mvn package' or set KB_JAR."
[[ -d "$KB_HOME" ]] || fail "KB_HOME not found: $KB_HOME"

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

info "backing up $KB_HOME -> $TARGET (database + raw originals)"
if ! java -jar "$JAR" --kb.home="$KB_HOME" --kb.mode=backup --kb.backup-dir="$TARGET"; then
    fail "backup command failed; partial output may remain in $TARGET for inspection."
fi

if ! java -jar "$JAR" --kb.home="$KB_HOME" --kb.mode=verify-backup --kb.restore-from="$TARGET"; then
    fail "backup verification failed: $TARGET"
fi

info "backup OK: $TARGET ($(du -sh "$TARGET" | cut -f1))"
info "verify with: scripts/kb-verify-restore.sh $TARGET"
