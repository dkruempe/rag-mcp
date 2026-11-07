#!/usr/bin/env bash
# Deployment preflight: compare build and corpus provenance of two KB homes.
#
# Both homes must be stopped (the command takes the single-writer lock):
#   scripts/deploy-check.sh /home/dominik/rag-mcp/data /srv/kb/data
#
# Exit 0 only when both report the same build SHA, neither is dirty, and the
# corpus fingerprints match. This is intentionally stricter than "rsync ran".
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAR="${KB_JAR:-$ROOT/target/kb.jar}"

usage() {
    echo "usage: $0 <source-kb-home> <target-kb-home>" >&2
    exit 2
}

[[ $# -eq 2 ]] || usage
SOURCE_HOME="$1"
TARGET_HOME="$2"

for home in "$SOURCE_HOME" "$TARGET_HOME"; do
    if [[ ! -d "$home" ]]; then
        echo "deploy-check: not a directory: $home" >&2
        exit 2
    fi
done
if [[ ! -f "$JAR" ]]; then
    echo "deploy-check: missing $JAR; run mvn package first" >&2
    exit 2
fi
if [[ -f "$SOURCE_HOME/instance.json" || -f "$TARGET_HOME/instance.json" ]]; then
    echo "deploy-check: stop serve for both KB homes before checking" >&2
    exit 2
fi

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

doctor() {
    local home="$1" out="$2"
    if ! KB_HOME="$home" java -jar "$JAR" --kb.home="$home" --kb.mode=doctor >"$out" 2>&1; then
        echo "deploy-check: doctor failed for $home; see $out" >&2
        return 1
    fi
}

doctor "$SOURCE_HOME" "$tmp/source.txt"
doctor "$TARGET_HOME" "$tmp/target.txt"

field() {
    local file="$1" key="$2"
    awk -v key="$key" '$1 == key ":" {print $2; exit}' "$file"
}

source_sha="$(field "$tmp/source.txt" build_sha)"
target_sha="$(field "$tmp/target.txt" build_sha)"
source_dirty="$(field "$tmp/source.txt" build_dirty)"
target_dirty="$(field "$tmp/target.txt" build_dirty)"
source_fp="$(field "$tmp/source.txt" corpus_fingerprint)"
target_fp="$(field "$tmp/target.txt" corpus_fingerprint)"

status=0
if [[ -z "$source_sha" || "$source_sha" == "unknown" ]]; then
    echo "deploy-check: source has no build SHA" >&2
    status=1
fi
if [[ -z "$target_sha" || "$target_sha" == "unknown" ]]; then
    echo "deploy-check: target has no build SHA" >&2
    status=1
fi
if [[ "$source_dirty" != "false" || "$target_dirty" != "false" ]]; then
    echo "deploy-check: dirty build (source=$source_dirty target=$target_dirty)" >&2
    status=1
fi
if [[ -z "$source_fp" || -z "$target_fp" ]]; then
    echo "deploy-check: missing corpus fingerprint" >&2
    status=1
fi
if [[ "$source_sha" != "$target_sha" ]]; then
    echo "deploy-check: build SHA differs (source=$source_sha target=$target_sha)" >&2
    status=1
fi
if [[ "$source_fp" != "$target_fp" ]]; then
    echo "deploy-check: corpus fingerprint differs" >&2
    echo "  source=$source_fp" >&2
    echo "  target=$target_fp" >&2
    status=1
fi

if [[ $status -eq 0 ]]; then
    echo "deploy-check OK"
    echo "  build_sha=$source_sha"
    echo "  corpus_fingerprint=$source_fp"
fi
exit "$status"
