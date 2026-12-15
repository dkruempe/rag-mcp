#!/usr/bin/env bash
# Guard for the frozen per-product holdout. Fails when the committed YAML
# differs from its SHA-256 manifest, so a tuning change cannot silently edit
# the holdout.
set -euo pipefail
cd "$(dirname "$0")/.."

DIR="src/main/resources/eval/holdout"
[[ -f "$DIR/holdout.sha256" ]] || { echo "holdout: missing $DIR/holdout.sha256" >&2; exit 2; }
[[ -f "$DIR/questions-holdout.yaml" ]] || { echo "holdout: missing YAML" >&2; exit 2; }

(
    cd "$DIR"
    sha256sum -c holdout.sha256
) || { echo "holdout: YAML does not match the frozen manifest" >&2; exit 1; }

echo "holdout OK ($DIR/questions-holdout.yaml)"
