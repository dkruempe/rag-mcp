#!/usr/bin/env bash
# Downloads the rendered "Common Application Properties" appendix of the
# Spring Boot reference documentation.
#
# The appendix cannot come from the spring-boot Git checkout: the page only
# includes partials that the Spring Boot build generates from configuration
# metadata (modules/appendix/partials/configuration-properties), so a checkout
# contains neither the property tables nor the partials. This script fetches
# the published page so an HTML_DIR source can index it.
#
# Usage: scripts/fetch-spring-boot-appendix.sh [version] [target-dir]
#   version      documentation line, default 4.0 (must match the source's version)
#   target-dir   default ${KB_HOME:-./data}/spring-boot-appendix
#
# The documentation site serves one page per minor line (4.0, not 4.0.9), so
# the appendix follows the 4.0.x docs and can drift from the pinned Git tag.
# Re-run after changing `version`/`ref` in examples/spring-boot-docs.yml.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="${1:-4.0}"
TARGET="${2:-${KB_HOME:-$ROOT/data}/spring-boot-appendix}"
URL="https://docs.spring.io/spring-boot/${VERSION}/appendix/application-properties/index.html"

mkdir -p "$TARGET"
echo "fetch  $URL"
curl -fL --retry 3 --retry-delay 3 --max-time 120 \
  -A "kb-ingest/1.0 (local knowledge base)" \
  -o "$TARGET/application-properties.html.part" "$URL"
mv "$TARGET/application-properties.html.part" "$TARGET/application-properties.html"

# Sidecar metadata wins over configJson; keep title/product/version/lang exact.
printf '{"title":"Common Application Properties","product":"spring-boot","version":"%s","lang":"en"}\n' \
  "$VERSION" > "$TARGET/application-properties.html.meta.json"

sha256sum "$TARGET/application-properties.html"
