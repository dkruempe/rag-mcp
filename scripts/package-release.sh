#!/usr/bin/env bash
# Build the release artifacts the installer and Homebrew formula consume:
#
#   target/release/kb-<version>.tar.gz        + .sha256  (Linux/macOS)
#   target/release/kb-<version>.zip           + .sha256  (Windows)
#
# Both archives contain: kb.jar, bin/rag-mcp, bin/rag-mcp.ps1, bin/rag-mcp.cmd,
# share/install.sh, share/install.ps1, LICENSE, NOTICE.
#
# Usage: scripts/package-release.sh [version]
# Environment: KB_JAR (default target/kb.jar), OUT_DIR (default target/release)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAR="${KB_JAR:-$ROOT/target/kb.jar}"
OUT_DIR="${OUT_DIR:-$ROOT/target/release}"

info() { printf 'package-release: %s\n' "$*"; }
die() { printf 'package-release: ERROR: %s\n' "$*" >&2; exit 1; }

if [ $# -ge 1 ] && [ -n "$1" ]; then
    VERSION="${1#v}"
else
    if command -v python3 >/dev/null 2>&1; then
        VERSION="$(python3 - "$ROOT/pom.xml" <<'PYEOF'
import sys
import xml.etree.ElementTree as ET
ns = {"m": "http://maven.apache.org/POM/4.0.0"}
print(ET.parse(sys.argv[1]).getroot().find("m:version", ns).text)
PYEOF
        )"
    else
        # The second <version> is the project version (the first is the parent).
        VERSION="$(sed -n 's:.*<version>\(.*\)</version>.*:\1:p' "$ROOT/pom.xml" | sed -n '2p')"
    fi
    case "$VERSION" in
        *-SNAPSHOT) VERSION="${VERSION%-SNAPSHOT}" ;;
    esac
fi
if ! [[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    die "invalid version '$VERSION' (expected X.Y.Z)"
fi

[ -f "$JAR" ] || die "kb.jar not found at $JAR; run 'mvn -B -ntp -DskipTests package' first"
[ -f "$ROOT/install/rag-mcp" ] || die "install/rag-mcp is missing"
[ -f "$ROOT/install/rag-mcp.ps1" ] || die "install/rag-mcp.ps1 is missing"
[ -f "$ROOT/install/rag-mcp.cmd" ] || die "install/rag-mcp.cmd is missing"
[ -f "$ROOT/install/install.sh" ] || die "install/install.sh is missing"
[ -f "$ROOT/install/install.ps1" ] || die "install/install.ps1 is missing"
BUILD_ZIP=false
if [ "${KB_PACKAGE_ZIP:-0}" = "1" ] || command -v zip >/dev/null 2>&1; then
    command -v zip >/dev/null 2>&1 \
        || die "KB_PACKAGE_ZIP=1 but zip is not installed"
    BUILD_ZIP=true
fi

NAME="kb-$VERSION"
STAGE="$OUT_DIR/$NAME"
ARCHIVE="$OUT_DIR/$NAME.tar.gz"
ZIP_ARCHIVE="$OUT_DIR/$NAME.zip"
rm -rf "$STAGE" "$ARCHIVE" "$ARCHIVE.sha256" "$ZIP_ARCHIVE" "$ZIP_ARCHIVE.sha256"
mkdir -p "$STAGE/bin" "$STAGE/share"

install -m 0644 "$JAR" "$STAGE/kb.jar"
install -m 0755 "$ROOT/install/rag-mcp" "$STAGE/bin/rag-mcp"
install -m 0755 "$ROOT/install/rag-mcp.ps1" "$STAGE/bin/rag-mcp.ps1"
install -m 0644 "$ROOT/install/rag-mcp.cmd" "$STAGE/bin/rag-mcp.cmd"
install -m 0755 "$ROOT/install/install.sh" "$STAGE/share/install.sh"
install -m 0755 "$ROOT/install/install.ps1" "$STAGE/share/install.ps1"
install -m 0644 "$ROOT/LICENSE" "$STAGE/LICENSE"
install -m 0644 "$ROOT/NOTICE" "$STAGE/NOTICE"

# Deterministic on GNU tar (the release workflow runs on Linux): sorted entries
# and a fixed timestamp make the SHA-256 reproducible across GNU build hosts.
# The BSD fallback is for the macOS installer tests and is not published.
export SOURCE_DATE_EPOCH="${SOURCE_DATE_EPOCH:-1704067200}"
if tar --version 2>/dev/null | grep -q 'GNU tar'; then
    tar --sort=name --mtime="@$SOURCE_DATE_EPOCH" --owner=0 --group=0 --numeric-owner \
        -czf "$ARCHIVE" -C "$OUT_DIR" "$NAME"
else
    tar -czf "$ARCHIVE" -C "$OUT_DIR" "$NAME"
fi

if command -v sha256sum >/dev/null 2>&1; then
    HASH="$(sha256sum "$ARCHIVE" | awk '{print $1}')"
else
    HASH="$(shasum -a 256 "$ARCHIVE" | awk '{print $1}')"
fi
printf '%s  %s\n' "$HASH" "$NAME.tar.gz" > "$ARCHIVE.sha256"

# The Windows installer consumes a zip because Expand-Archive is part of
# Windows PowerShell without any extra tooling. The payload is identical.
ZIP_HASH=""
if [ "$BUILD_ZIP" = "true" ]; then
    ( cd "$OUT_DIR" && zip -q -X -r "$NAME.zip" "$NAME" )
    if command -v sha256sum >/dev/null 2>&1; then
        ZIP_HASH="$(sha256sum "$ZIP_ARCHIVE" | awk '{print $1}')"
    else
        ZIP_HASH="$(shasum -a 256 "$ZIP_ARCHIVE" | awk '{print $1}')"
    fi
    printf '%s  %s\n' "$ZIP_HASH" "$NAME.zip" > "$ZIP_ARCHIVE.sha256"
    # Both archives must ship the same tree: a Windows install that silently
    # lacks a file (or the other way round) is the failure mode this guards.
    TAR_LIST="$(tar -tzf "$ARCHIVE" | sed 's:/*$::' | sort)"
    if command -v zipinfo >/dev/null 2>&1; then
        ZIP_LIST="$(zipinfo -1 "$ZIP_ARCHIVE" | sed 's:/*$::' | sort)"
    elif command -v unzip >/dev/null 2>&1; then
        ZIP_LIST="$(unzip -Z1 "$ZIP_ARCHIVE" | sed 's:/*$::' | sort)"
    else
        die "zipinfo or unzip is required to compare the archives"
    fi
    [ "$TAR_LIST" = "$ZIP_LIST" ] \
        || die "tar.gz and zip contents differ"
fi

cat > "$OUT_DIR/release-facts.env" <<EOF
KB_RELEASE_VERSION=$VERSION
KB_RELEASE_ARCHIVE=$ARCHIVE
KB_RELEASE_SHA256=$HASH
KB_RELEASE_ZIP=$ZIP_ARCHIVE
KB_RELEASE_ZIP_SHA256=$ZIP_HASH
EOF

info "version $VERSION"
info "archive $ARCHIVE"
info "sha256  $HASH"
if [ "$BUILD_ZIP" = "true" ]; then
    info "zip     $ZIP_ARCHIVE"
    info "sha256  $ZIP_HASH"
fi
