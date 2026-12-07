#!/usr/bin/env bash
# Render the Homebrew formula for a published release.
#
# Usage: scripts/render-homebrew-formula.sh <version> <sha256> [output]
# The release workflow runs this after package-release.sh and publishes the
# result as a release asset. A tap can then use:
#   brew tap dkruempe/rag-mcp https://github.com/dkruempe/rag-mcp
#   brew install rag-mcp
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TEMPLATE="$ROOT/install/homebrew/rag-mcp.rb.tpl"

if [ $# -lt 2 ]; then
    printf 'usage: %s <version> <sha256> [output]\n' "$0" >&2
    exit 2
fi
VERSION="${1#v}"
SHA256="$2"
OUTPUT="${3:-$ROOT/Formula/rag-mcp.rb}"

if ! [[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    echo "invalid version: $VERSION (expected X.Y.Z)" >&2
    exit 2
fi
case "$SHA256" in *[!0-9a-fA-F]*|"") echo "invalid sha256: $SHA256" >&2; exit 2 ;; esac
[ "${#SHA256}" -eq 64 ] || { echo "sha256 must be 64 hex characters" >&2; exit 2; }

mkdir -p "$(dirname "$OUTPUT")"
sed -e "s/__VERSION__/$VERSION/g" -e "s/__SHA256__/$SHA256/g" "$TEMPLATE" > "$OUTPUT"
chmod 0644 "$OUTPUT"
printf 'render-homebrew-formula: %s (version %s)\n' "$OUTPUT" "$VERSION"
