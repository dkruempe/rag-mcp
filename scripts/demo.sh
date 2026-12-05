#!/usr/bin/env bash
# One-command demo: create a home, ingest the bundled demo corpus, serve it.
#
# Usage:
#   scripts/demo.sh                 # home ./demo-data, port 8080
#   KB_HOME=/tmp/kb-demo scripts/demo.sh
#   KB_PORT=18080 scripts/demo.sh
#
# Stop with Ctrl-C. The demo corpus is small; it exists to show the UI and the
# MCP endpoint, not to answer real questions. Point real sources at it afterwards
# (docs/USAGE.md#connecting-sources).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HOME_DIR="${KB_HOME:-$ROOT/demo-data}"
JAR="${KB_JAR:-$ROOT/target/kb.jar}"
PORT="${KB_PORT:-8080}"

info() { echo "demo: $*"; }
fail() { echo "demo: ERROR: $*" >&2; exit 1; }

info "home=$HOME_DIR port=$PORT"

if [[ -f "$HOME_DIR/instance.json" ]]; then
    PID="$(sed -n 's/.*"pid"[[:space:]]*:[[:space:]]*\([0-9][0-9]*\).*/\1/p' \
        "$HOME_DIR/instance.json" | head -n1)"
    if [[ -n "$PID" ]] && kill -0 "$PID" 2>/dev/null; then
        fail "kb is already running for $HOME_DIR (pid $PID); stop it first"
    fi
fi

if [[ ! -f "$JAR" ]]; then
    info "missing $JAR; building it (needs JDK 21 and Maven)"
    (cd "$ROOT" && mvn -B -ntp -DskipTests package)
fi

info "creating layout and demo corpus (idempotent)"
java -jar "$JAR" --kb.mode=init --kb.home="$HOME_DIR"

info "ingesting the demo corpus"
java -jar "$JAR" \
    --spring.config.additional-location="file:$HOME_DIR/application.yml" \
    --kb.home="$HOME_DIR" \
    --kb.mode=batch

info "serving on http://127.0.0.1:$PORT/  (Ctrl-C stops it)"
info "MCP endpoint: http://127.0.0.1:$PORT/mcp"
if [[ ! -f "$HOME_DIR/models/multilingual-e5-base.onnx" ]]; then
    info "no embedding model in this home: keyword search only"
    info "for vectors: KB_HOME=$HOME_DIR scripts/download-model.sh, then restart"
fi
exec java -jar "$JAR" \
    --spring.config.additional-location="file:$HOME_DIR/application.yml" \
    --kb.home="$HOME_DIR" \
    --server.port="$PORT" \
    --kb.mcp.port="$PORT"
