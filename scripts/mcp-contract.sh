#!/usr/bin/env bash
# End-to-end MCP tool-surface contract test.
#
# Starts a real serve process on an isolated demo home, performs the MCP
# initialize/tools/list handshake, and verifies the six read-only tools and all
# four annotation hints. The JSON transcript is the evidence used for M8ven /
# directory submissions.
#
# Usage: scripts/mcp-contract.sh
# Environment:
#   KB_JAR      jar to test (default target/kb.jar)
#   KB_CONTRACT_PORT  port (default 18090)
#   KB_CONTRACT_OUT   transcript path (default target/mcp-tools.json)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAR="${KB_JAR:-$ROOT/target/kb.jar}"
PORT="${KB_CONTRACT_PORT:-18090}"
OUT="${KB_CONTRACT_OUT:-$ROOT/target/mcp-tools.json}"
HOME_DIR="$(mktemp -d "${TMPDIR:-/tmp}/kb-mcp-contract.XXXXXX")"
TOKEN="contract-$(date +%s)-$RANDOM"
LOG="$HOME_DIR/server.log"
PID=""

cleanup() {
    if [ -n "$PID" ] && kill -0 "$PID" 2>/dev/null; then
        kill "$PID" 2>/dev/null || true
        wait "$PID" 2>/dev/null || true
    fi
    rm -rf "$HOME_DIR"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

[ -f "$JAR" ] || { echo "mcp-contract: jar not found: $JAR" >&2; exit 2; }
command -v python3 >/dev/null 2>&1 || { echo "mcp-contract: python3 is required" >&2; exit 2; }

java -jar "$JAR" --kb.home="$HOME_DIR" --kb.mode=init >/dev/null
java -jar "$JAR" --kb.home="$HOME_DIR" \
    --spring.config.additional-location="file:$HOME_DIR/application.yml" \
    --kb.mode=batch >/dev/null

KB_MCP_TOKEN="$TOKEN" java -jar "$JAR" --kb.home="$HOME_DIR" \
    --spring.config.additional-location="file:$HOME_DIR/application.yml" \
    --kb.mcp.host=127.0.0.1 --kb.mcp.port="$PORT" >"$LOG" 2>&1 &
PID=$!

for _ in $(seq 1 90); do
    if curl -fsS "http://127.0.0.1:$PORT/actuator/health" >/dev/null 2>&1; then
        break
    fi
    if ! kill -0 "$PID" 2>/dev/null; then
        tail -n 60 "$LOG" >&2 || true
        echo "mcp-contract: serve exited before becoming healthy" >&2
        exit 1
    fi
    sleep 1
done
curl -fsS "http://127.0.0.1:$PORT/actuator/health" >/dev/null

python3 "$ROOT/scripts/mcp-probe.py" \
    --url "http://127.0.0.1:$PORT/mcp" --token "$TOKEN" --output "$OUT"

# The checked-in manifest must stay a faithful mirror of the default surface;
# scanners that cannot run Java read it instead of the SDK builders.
python3 - "$OUT" "$ROOT/mcp-tools.json" <<'PY'
import json
import sys

live = json.load(open(sys.argv[1], encoding="utf-8"))
manifest = json.load(open(sys.argv[2], encoding="utf-8"))
annotations = {tool["name"]: tool["annotations"] for tool in live["tools"]}
defaults = [tool for tool in manifest["tools"] if tool.get("surface") == "default"]
assert {tool["name"] for tool in defaults} == set(annotations), (
    "mcp-tools.json default surface differs from tools/list")
for tool in defaults:
    declared = tool["annotations"]
    for hint in ("readOnlyHint", "destructiveHint", "idempotentHint", "openWorldHint"):
        assert isinstance(declared.get(hint), bool), f"{tool['name']}.{hint} missing"
        assert declared[hint] is annotations[tool["name"]][hint], (
            f"{tool['name']}.{hint} differs from tools/list")
print("mcp-contract: mcp-tools.json matches the default surface")
PY

echo "mcp-contract: OK ($OUT)"
