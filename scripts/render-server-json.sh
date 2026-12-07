#!/usr/bin/env bash
# Render the MCP Registry server.json for a deployed public base URL.
#
# Usage: scripts/render-server-json.sh https://rag-mcp.example.org [version] [output]
# The output defaults to ./server.json. It is generated per deployment and is not
# committed; publish it with `mcp-publisher publish`.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if [ $# -lt 1 ]; then
    printf 'usage: %s <https-base-url> [version] [output]\n' "$0" >&2
    exit 2
fi
BASE_URL="${1%/}"
VERSION="${2:-}"
OUTPUT="${3:-$ROOT/server.json}"

case "$BASE_URL" in
    https://*) ;;
    *) echo "base URL must start with https://" >&2; exit 2 ;;
esac

if [ -z "$VERSION" ]; then
    if command -v python3 >/dev/null 2>&1; then
        VERSION="$(python3 - "$ROOT/pom.xml" <<'PY'
import sys
import xml.etree.ElementTree as ET
ns = {"m": "http://maven.apache.org/POM/4.0.0"}
print(ET.parse(sys.argv[1]).getroot().find("m:version", ns).text)
PY
        )"
    else
        VERSION="$(sed -n 's:.*<version>\(.*\)</version>.*:\1:p' "$ROOT/pom.xml" | sed -n '2p')"
    fi
    VERSION="${VERSION%-SNAPSHOT}"
fi
case "$VERSION" in
    *[!0-9.]*|"") echo "invalid version: $VERSION" >&2; exit 2 ;;
esac

sed -e "s|__BASE_URL__|$BASE_URL|g" -e "s|__VERSION__|$VERSION|g" \
    "$ROOT/server.json.tpl" > "$OUTPUT"
python3 -m json.tool "$OUTPUT" >/dev/null
printf 'render-server-json: %s (version %s)\n' "$OUTPUT" "$VERSION"
