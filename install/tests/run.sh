#!/usr/bin/env bash
# Installer, update, backup and uninstall tests. Runs in temporary directories
# without root and without network: the release is built locally and served
# through file://.
#
# Usage: install/tests/run.sh
# Environment: KB_JAR (default target/kb.jar), KEEP_TEST_DIR=1 keeps the sandbox.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
KB_JAR="${KB_JAR:-$ROOT/target/kb.jar}"
WORK="$(mktemp -d "${TMPDIR:-/tmp}/rag-mcp-installer-tests.XXXXXX")"
REL="$WORK/releases"
PASS=0
FAIL=0

cleanup() {
    if [ "${KEEP_TEST_DIR:-0}" = "1" ]; then
        printf 'tests: kept %s\n' "$WORK"
    else
        rm -rf "$WORK"
    fi
}
trap cleanup EXIT
trap 'exit 130' INT TERM

ok() { PASS=$((PASS + 1)); printf '  ok   %s\n' "$*"; }
not_ok() { FAIL=$((FAIL + 1)); printf '  FAIL %s\n' "$*"; }
check() { if eval "$2"; then ok "$1"; else not_ok "$1"; fi; }
except_fail() {
    local name="$1"; shift
    if "$@" >/dev/null 2>&1; then
        not_ok "$name"
    else
        ok "$name"
    fi
}

section() { printf '\n== %s ==\n' "$*"; }

sha256_of() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum | awk '{print $1}'
    else
        shasum -a 256 | awk '{print $1}'
    fi
}

[ -f "$KB_JAR" ] || { echo "KB_JAR not found: $KB_JAR (run mvn -DskipTests package)" >&2; exit 2; }
mkdir -p "$REL"
OUT_DIR="$REL" KB_JAR="$KB_JAR" "$ROOT/scripts/package-release.sh" 0.2.0 >/dev/null
OUT_DIR="$REL" KB_JAR="$KB_JAR" "$ROOT/scripts/package-release.sh" 0.2.1 >/dev/null

install_here() {
    local base="$1" version="$2"; shift 2
    RAG_MCP_BASE_URL="file://$REL" bash "$ROOT/install/install.sh" \
        --version "$version" \
        --prefix "$base/app" --config "$base/config" --data "$base/data" \
        --logs "$base/logs" --bin "$base/bin" --no-service --no-start "$@"
}

install_with_service() {
    local base="$1" version="$2"
    RAG_MCP_BASE_URL="file://$REL" bash "$ROOT/install/install.sh" \
        --version "$version" \
        --prefix "$base/app" --config "$base/config" --data "$base/data" \
        --logs "$base/logs" --bin "$base/bin" --no-start
}

cli() {
    local base="$1"; shift
    RAG_MCP_CONFIG_DIR="$base/config" RAG_MCP_BASE_URL="file://$REL" \
        "$base/bin/rag-mcp" "$@"
}

section "fresh install is complete and idempotent"
BASE="$WORK/fresh"
if install_here "$BASE" 0.2.0 >"$WORK/fresh.log" 2>&1; then
    ok "install exits 0"
else
    not_ok "install exits 0"
    sed 's/^/    /' "$WORK/fresh.log" >&2
fi
check "current symlink exists" "[ -L '$BASE/app/current' ]"
check "jar is installed" "[ -f '$BASE/app/current/kb.jar' ]"
check "launcher is installed" "[ -x '$BASE/bin/rag-mcp' ]"
check "config exists" "[ -f '$BASE/config/application.yml' ]"
check "install.env exists" "[ -f '$BASE/config/install.env' ]"
check "token has at least 32 characters" "[ \"\$(wc -c < '$BASE/config/mcp-token')\" -ge 32 ]"
check "data directory exists" "[ -d '$BASE/data/derby' ]"
check "config is owner-only" "[ \"\$(stat -c %a '$BASE/config' 2>/dev/null || stat -f %Lp '$BASE/config')\" = '700' ]"
check "token is 0600" "[ \"\$(stat -c %a '$BASE/config/mcp-token' 2>/dev/null || stat -f %Lp '$BASE/config/mcp-token')\" = '600' ]"
check "install.env is 0600" "[ \"\$(stat -c %a '$BASE/config/install.env' 2>/dev/null || stat -f %Lp '$BASE/config/install.env')\" = '600' ]"
check "data directory is 0700" "[ \"\$(stat -c %a '$BASE/data' 2>/dev/null || stat -f %Lp '$BASE/data')\" = '700' ]"
VERSION_OUT="$(cli "$BASE" version)"
check "version command" "printf '%s' '$VERSION_OUT' | grep -q '0.2.0'"
check "config path command" "[ \"\$(cli '$BASE' config path)\" = '$BASE/config/application.yml' ]"
check "CLI finds a custom config without RAG_MCP_CONFIG_DIR" \
    "[ \"\$(env -u RAG_MCP_CONFIG_DIR '$BASE/bin/rag-mcp' config path)\" = '$BASE/config/application.yml' ]"

TOKEN_BEFORE="$(cat "$BASE/config/mcp-token")"
printf 'keep me\n' > "$BASE/data/USER-DATA"
if install_here "$BASE" 0.2.0 >"$WORK/fresh-again.log" 2>&1; then
    ok "second install exits 0"
else
    not_ok "second install exits 0"
fi
check "token is preserved" "[ \"\$(cat '$BASE/config/mcp-token')\" = '$TOKEN_BEFORE' ]"
check "user data is preserved" "grep -q 'keep me' '$BASE/data/USER-DATA'"

section "checksum and archive validation"
BAD="$WORK/bad"
cp -a "$REL" "$BAD"
printf '%064d  kb-0.2.0.tar.gz\n' 0 > "$BAD/kb-0.2.0.tar.gz.sha256"
except_fail "wrong checksum is rejected" env RAG_MCP_BASE_URL="file://$BAD" \
    bash "$ROOT/install/install.sh" --version 0.2.0 --prefix "$WORK/bad-app" \
    --config "$WORK/bad-config" --data "$WORK/bad-data" --logs "$WORK/bad-logs" \
    --bin "$WORK/bad-bin" --no-service --no-start
check "no current symlink after failure" "[ ! -e '$WORK/bad-app/current' ]"
rm -f "$BAD/kb-0.2.0.tar.gz.sha256"
except_fail "missing checksum is rejected" env RAG_MCP_BASE_URL="file://$BAD" \
    bash "$ROOT/install/install.sh" --version 0.2.0 --prefix "$WORK/bad2-app" \
    --config "$WORK/bad2-config" --data "$WORK/bad2-data" --logs "$WORK/bad2-logs" \
    --bin "$WORK/bad2-bin" --no-service --no-start

section "release archive with a symlink is rejected"
EVIL="$WORK/evil"
mkdir -p "$EVIL/kb-0.2.0/bin"
printf 'jar' > "$EVIL/kb-0.2.0/kb.jar"
printf '#!/bin/sh\n' > "$EVIL/kb-0.2.0/bin/rag-mcp"
ln -s /etc/passwd "$EVIL/kb-0.2.0/escape"
tar -czf "$EVIL/kb-0.2.0.tar.gz" -C "$EVIL" kb-0.2.0
if command -v sha256sum >/dev/null 2>&1; then
    EVIL_HASH="$(sha256sum "$EVIL/kb-0.2.0.tar.gz" | awk '{print $1}')"
else
    EVIL_HASH="$(shasum -a 256 "$EVIL/kb-0.2.0.tar.gz" | awk '{print $1}')"
fi
printf '%s  kb-0.2.0.tar.gz\n' "$EVIL_HASH" > "$EVIL/kb-0.2.0.tar.gz.sha256"
except_fail "symlink in the archive is rejected" env RAG_MCP_BASE_URL="file://$EVIL" \
    bash "$ROOT/install/install.sh" --version 0.2.0 --prefix "$WORK/evil-app" \
    --config "$WORK/evil-config" --data "$WORK/evil-data" --logs "$WORK/evil-logs" \
    --bin "$WORK/evil-bin" --no-service --no-start
check "evil archive installed nothing" "[ ! -e '$WORK/evil-app/current' ]"

section "old Java is rejected with guidance"
FAKE="$WORK/fakebin"
mkdir -p "$FAKE"
cat > "$FAKE/java" <<EOF
#!/usr/bin/env bash
if [ "\${1:-}" = "-version" ]; then
    echo 'openjdk version "17.0.9" 2024-10-15' >&2
    exit 0
fi
exec "$(command -v java)" "\$@"
EOF
chmod +x "$FAKE/java"
OUT="$(env -u JAVA_HOME PATH="$FAKE:$PATH" RAG_MCP_BASE_URL="file://$REL" \
    bash "$ROOT/install/install.sh" --version 0.2.0 --prefix "$WORK/old-app" \
    --config "$WORK/old-config" --data "$WORK/old-data" --logs "$WORK/old-logs" \
    --bin "$WORK/old-bin" --no-service --no-start 2>&1)"
if printf '%s' "$OUT" | grep -q 'Java 21'; then ok "mentions Java 21"; else not_ok "mentions Java 21"; fi

section "unsupported operating system is rejected"
OUT="$(env RAG_MCP_TEST_OS=FreeBSD RAG_MCP_BASE_URL="file://$REL" \
    bash "$ROOT/install/install.sh" --version 0.2.0 --prefix "$WORK/os-app" \
    --config "$WORK/os-config" --data "$WORK/os-data" --logs "$WORK/os-logs" \
    --bin "$WORK/os-bin" --no-service --no-start 2>&1)" || true
if printf '%s' "$OUT" | grep -q 'unsupported operating system'; then
    ok "explains the unsupported OS"
else
    not_ok "explains the unsupported OS"
fi

section "doctor creates the database and backup captures database and raw"
BASE="$WORK/backup"
install_here "$BASE" 0.2.0 >/dev/null 2>&1
cli "$BASE" doctor >/dev/null 2>&1 || true
check "derby database exists after doctor" "[ -f '$BASE/data/derby/kb/service.properties' ]"
BLOB_CONTENT="raw original"
BLOB_HASH="$(printf '%s' "$BLOB_CONTENT" | sha256_of)"
mkdir -p "$BASE/data/raw/${BLOB_HASH:0:2}"
printf '%s' "$BLOB_CONTENT" > "$BASE/data/raw/${BLOB_HASH:0:2}/$BLOB_HASH"
if cli "$BASE" backup "$BASE/data/backup/test-backup" >"$WORK/backup.log" 2>&1; then
    ok "backup exits 0"
else
    not_ok "backup exits 0"
    sed 's/^/    /' "$WORK/backup.log" >&2
fi
check "backup manifest exists" "[ -f '$BASE/data/backup/test-backup/manifest.json' ]"
check "backup contains Derby" "[ -f '$BASE/data/backup/test-backup/database/kb/service.properties' ]"
check "backup contains raw blob" "[ -f '$BASE/data/backup/test-backup/raw/${BLOB_HASH:0:2}/$BLOB_HASH' ]"

section "update keeps data, creates a pre-update backup and is reversible"
BASE="$WORK/update"
install_here "$BASE" 0.2.0 >/dev/null 2>&1
printf 'survives update\n' > "$BASE/data/USER-DATA"
if cli "$BASE" update --version 0.2.1 --no-start >"$WORK/update.log" 2>&1; then
    ok "update exits 0"
else
    not_ok "update exits 0"
    sed 's/^/    /' "$WORK/update.log" >&2
fi
VERSION_OUT="$(cli "$BASE" version)"
check "update switches the version" "printf '%s' '$VERSION_OUT' | grep -q '0.2.1'"
check "current symlink points at the new version" "[ \"\$(readlink '$BASE/app/current')\" = 'versions/0.2.1' ]"
check "update keeps custom config discoverable" \
    "[ \"\$(env -u RAG_MCP_CONFIG_DIR '$BASE/bin/rag-mcp' config path)\" = '$BASE/config/application.yml' ]"
check "user data survives the update" "grep -q 'survives update' '$BASE/data/USER-DATA'"
check "old version stays installed for rollback" "[ -d '$BASE/app/versions/0.2.0' ]"
check "pre-update backup exists" "find '$BASE/data/backup' -maxdepth 1 -name 'pre-update-*' | grep -q ."
check "pre-update backup has a manifest" "find '$BASE/data/backup' -maxdepth 2 -name manifest.json | grep -q ."
# Update without --version uses the operator env or the release API; here the
# env pins the target so the test stays offline.
if env RAG_MCP_CONFIG_DIR="$BASE/config" RAG_MCP_BASE_URL="file://$REL" \
    RAG_MCP_VERSION=0.2.1 "$BASE/bin/rag-mcp" update >"$WORK/update-same.log" 2>&1; then
    ok "repeat update is a no-op"
else
    not_ok "repeat update is a no-op"
fi
check "no-op message" "grep -q 'already at version' '$WORK/update-same.log'"

section "a failed update rolls back to the previous version"
BASE="$WORK/rollback"
install_here "$BASE" 0.2.0 >/dev/null 2>&1
BADREL="$WORK/badrel"
mkdir -p "$BADREL/kb-0.2.2/bin"
cp "$REL/kb-0.2.0/bin/rag-mcp" "$BADREL/kb-0.2.2/bin/rag-mcp"
printf 'not a jar\n' > "$BADREL/kb-0.2.2/kb.jar"
tar -czf "$BADREL/kb-0.2.2.tar.gz" -C "$BADREL" kb-0.2.2
if command -v sha256sum >/dev/null 2>&1; then
    BAD_HASH="$(sha256sum "$BADREL/kb-0.2.2.tar.gz" | awk '{print $1}')"
else
    BAD_HASH="$(shasum -a 256 "$BADREL/kb-0.2.2.tar.gz" | awk '{print $1}')"
fi
printf '%s  kb-0.2.2.tar.gz\n' "$BAD_HASH" > "$BADREL/kb-0.2.2.tar.gz.sha256"
except_fail "invalid update exits non-zero" env RAG_MCP_CONFIG_DIR="$BASE/config" \
    RAG_MCP_BASE_URL="file://$BADREL" "$BASE/bin/rag-mcp" update --version 0.2.2
VERSION_OUT="$(cli "$BASE" version)"
check "failed update keeps the old version" "printf '%s' '$VERSION_OUT' | grep -q '0.2.0'"
check "failed update restores the old symlink" \
    "[ \"\$(readlink '$BASE/app/current')\" = 'versions/0.2.0' ]"
check "failed update leaves a pre-update backup" \
    "find '$BASE/data/backup' -maxdepth 1 -name 'pre-update-*' | grep -q ."

section "uninstall keeps user data by default"
BASE="$WORK/uninstall"
install_here "$BASE" 0.2.0 >/dev/null 2>&1
printf 'precious\n' > "$BASE/data/PRECIOUS"
printf 'secret\n' > "$BASE/config/PRECIOUS"
if cli "$BASE" uninstall --yes >"$WORK/uninstall.log" 2>&1; then
    ok "uninstall exits 0"
else
    not_ok "uninstall exits 0"
    sed 's/^/    /' "$WORK/uninstall.log" >&2
fi
check "program directory is gone" "[ ! -d '$BASE/app' ]"
check "launcher is gone" "[ ! -e '$BASE/bin/rag-mcp' ]"
check "data is kept" "[ -f '$BASE/data/PRECIOUS' ]"
check "config is kept" "[ -f '$BASE/config/PRECIOUS' ]"

section "uninstall --purge needs confirmation and deletes data"
BASE="$WORK/purge"
install_here "$BASE" 0.2.0 >/dev/null 2>&1
except_fail "purge without --yes and without input is refused" \
    env RAG_MCP_CONFIG_DIR="$BASE/config" bash -c \
    "printf '' | '$BASE/bin/rag-mcp' uninstall --purge"
check "refused purge kept data" "[ -d '$BASE/data' ]"
check "refused purge kept the program" "[ -x '$BASE/bin/rag-mcp' ]"
if cli "$BASE" uninstall --purge --yes >/dev/null 2>&1; then
    ok "confirmed purge exits 0"
else
    not_ok "confirmed purge exits 0"
fi
check "purge removes data" "[ ! -d '$BASE/data' ]"
check "purge removes config" "[ ! -d '$BASE/config' ]"

section "service unit is rendered on Linux"
if [ "$(uname -s)" = "Linux" ]; then
    BASE="$WORK/service"
    export HOME="$WORK/service-home"
    export XDG_CONFIG_HOME="$HOME/.config"
    mkdir -p "$HOME"
    if install_with_service "$BASE" 0.2.0 >"$WORK/service.log" 2>&1; then
        ok "install with service generation exits 0"
    else
        not_ok "install with service generation exits 0"
    fi
    UNIT="$HOME/.config/systemd/user/rag-mcp.service"
    check "systemd unit exists" "[ -f '$UNIT' ]"
    check "unit runs __serve" "grep -q 'ExecStart=.* __serve' '$UNIT'"
    check "unit uses full protection for a /tmp prefix" "grep -q 'ProtectSystem=full' '$UNIT'"
    check "unit disables PrivateTmp for a /tmp prefix" "grep -q 'PrivateTmp=false' '$UNIT'"
    check "unit writes logs outside the data dir" "grep -q 'KB_LOG_FILE=.*/logs/kb.log' '$UNIT'"
    if command -v systemd-analyze >/dev/null 2>&1; then
        if systemd-analyze verify "$UNIT" 2>"$WORK/systemd-verify.log"; then
            ok "systemd-analyze verify accepts the unit"
        else
            not_ok "systemd-analyze verify accepts the unit"
            sed 's/^/    /' "$WORK/systemd-verify.log" >&2
        fi
    fi
else
    printf '  skip systemd unit test on %s\n' "$(uname -s)"
fi

if [ "$(uname -s)" = "Linux" ]; then
section "system install planning (no root required for --dry-run)"
FAKEID="$WORK/fakeid"
mkdir -p "$FAKEID"
cat > "$FAKEID/id" <<'EOF'
#!/usr/bin/env bash
if [ "${1:-}" = "-u" ]; then echo 0; exit 0; fi
exec /usr/bin/id "$@"
EOF
chmod +x "$FAKEID/id"
OUT="$(env PATH="$FAKEID:$PATH" RAG_MCP_BASE_URL="file://$REL" \
    bash "$ROOT/install/install.sh" --version 0.2.0 --system --dry-run 2>&1)"
check "system dry run plans /opt/rag-mcp" "printf '%s' '$OUT' | grep -q '/opt/rag-mcp'"
check "system dry run plans /etc/rag-mcp" "printf '%s' '$OUT' | grep -q '/etc/rag-mcp'"
check "system dry run plans /var/lib/rag-mcp" "printf '%s' '$OUT' | grep -q '/var/lib/rag-mcp'"
check "system dry run changes nothing" "[ ! -e /opt/rag-mcp ]"
fi

section "default layout keeps data on uninstall"
BASE="$WORK/default-layout"
RAG_MCP_BASE_URL="file://$REL" bash "$ROOT/install/install.sh" \
    --version 0.2.0 --prefix "$BASE" --config "$WORK/default-config" \
    --logs "$WORK/default-logs" --bin "$WORK/default-bin" --no-service --no-start \
    >"$WORK/default.log" 2>&1
check "default data directory is below the prefix" "[ -d '$BASE/data' ]"
printf 'precious\n' > "$BASE/data/PRECIOUS"
if env RAG_MCP_CONFIG_DIR="$WORK/default-config" "$WORK/default-bin/rag-mcp" \
    uninstall --yes >"$WORK/default-uninstall.log" 2>&1; then
    ok "default-layout uninstall exits 0"
else
    not_ok "default-layout uninstall exits 0"
fi
check "default-layout uninstall keeps the knowledge base" "[ -f '$BASE/data/PRECIOUS' ]"
check "default-layout uninstall removes the program" "[ ! -d '$BASE/versions' ]"

section "paths with spaces survive install, update and uninstall"
BASE="$WORK/space dir"
if install_here "$BASE" 0.2.0 >"$WORK/space.log" 2>&1; then
    ok "install with spaces in paths exits 0"
else
    not_ok "install with spaces in paths exits 0"
fi
check "spaced config path is discoverable" \
    "[ \"\$(env -u RAG_MCP_CONFIG_DIR '$BASE/bin/rag-mcp' config path)\" = '$BASE/config/application.yml' ]"
check "spaced install.env keeps the path quoted" "grep -q \"^RAG_MCP_CONFIG_DIR='$BASE/config'\" '$BASE/config/install.env'"
RAG_MCP_CONFIG_DIR="$BASE/config" "$BASE/bin/rag-mcp" uninstall --yes >/dev/null 2>&1
check "spaced uninstall keeps data" "[ -d '$BASE/data' ]"

section "dry run makes no changes"
OUT="$(RAG_MCP_BASE_URL="file://$REL" bash "$ROOT/install/install.sh" --version 0.2.0 \
    --prefix "$WORK/dry-app" --config "$WORK/dry-config" --data "$WORK/dry-data" \
    --logs "$WORK/dry-logs" --bin "$WORK/dry-bin" --no-service --no-start --dry-run 2>&1)"
check "dry run reports" "printf '%s' '$OUT' | grep -q 'no changes made'"
check "dry run creates nothing" "[ ! -e '$WORK/dry-app' ]"

printf '\n%d passed, %d failed\n' "$PASS" "$FAIL"
[ "$FAIL" -eq 0 ]
