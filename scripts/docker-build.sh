#!/usr/bin/env bash
# Build the image with a real commit stamp. A plain `docker build` has no .git
# in its context and therefore reports build_sha=unknown / dirty=true.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
IMAGE="${1:-kb:local}"

if [[ ! -e "$ROOT/.git" ]]; then
    echo "docker-build: $ROOT is not a git worktree; pass a tagged release instead" >&2
    exit 2
fi

SHA="$(git -C "$ROOT" rev-parse HEAD)"
BRANCH="$(git -C "$ROOT" branch --show-current 2>/dev/null || true)"
[[ -n "$BRANCH" ]] || BRANCH="detached"
if [[ -n "$(git -C "$ROOT" status --porcelain)" ]]; then
    DIRTY=true
else
    DIRTY=false
fi
BUILD_TIME="$(date -u +%Y-%m-%dT%H:%M:%SZ)"

echo "docker-build: image=$IMAGE sha=$SHA dirty=$DIRTY branch=$BRANCH"
exec docker build -t "$IMAGE" \
    --build-arg KB_BUILD_SHA="$SHA" \
    --build-arg KB_BUILD_DIRTY="$DIRTY" \
    --build-arg KB_BUILD_BRANCH="$BRANCH" \
    --build-arg KB_BUILD_TIME="$BUILD_TIME" \
    "$ROOT"
