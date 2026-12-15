#!/usr/bin/env bash
# Starts an isolated RAG-MCP instance for Playwright.
#
# The E2E home is intentionally separate from ./data: the test must not touch a
# developer's index, and the admin password is a disposable test fixture.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
jar="$root/target/kb.jar"
port="${E2E_PORT:-18080}"
admin_user="${E2E_ADMIN_USER:-admin}"
admin_password="${E2E_ADMIN_PASSWORD:-e2e-admin-password}"

if [[ ! -f "$jar" ]]; then
  echo "target/kb.jar is missing. Run: mvn -B -ntp -DskipTests package" >&2
  exit 1
fi

if [[ -n "${KB_E2E_HOME:-}" ]]; then
  home="$KB_E2E_HOME"
  owns_home=0
else
  base="${KB_E2E_TMPDIR:-${TMPDIR:-/tmp}}"
  mkdir -p "$base"
  home="$(mktemp -d "$base/kb-e2e-XXXXXX")"
  owns_home=1
fi

export KB_HOME="$home"
export KB_ADMIN_ENABLED=true
export KB_ADMIN_USER="$admin_user"
export KB_ADMIN_PASSWORD="$admin_password"
export KB_MCP_TOKEN="${KB_MCP_TOKEN:-e2e-local-token}"

cleanup() {
  if [[ -n "${pid:-}" ]]; then
    kill "$pid" 2>/dev/null || true
    wait "$pid" 2>/dev/null || true
  fi
  if [[ "$owns_home" -eq 1 ]]; then
    rm -rf "$home"
  fi
}
trap cleanup EXIT INT TERM

java -jar "$jar" --kb.home="$home" --kb.mode=init >/dev/null
java -jar "$jar" \
  --kb.home="$home" \
  --kb.mode=serve \
  --kb.mcp.port="$port" \
  --server.port="$port" &
pid=$!

wait "$pid"
