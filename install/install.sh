#!/usr/bin/env bash
# rag-mcp installer for Linux and macOS.
#
#   curl -fsSL https://raw.githubusercontent.com/dkruempe/rag-mcp/main/install/install.sh | bash
#
# It installs a published release, verifies its SHA-256, keeps program and user
# data strictly separate, and never overwrites an existing configuration, token
# or knowledge base. Re-running is safe.
#
# Options:
#   --version V        Release to install (default: latest GitHub release)
#   --prefix DIR       Program root (default: ~/.local/share/rag-mcp)
#   --config DIR       Configuration directory (default: ~/.config/rag-mcp)
#   --data DIR         Knowledge base home (default: <prefix>/data)
#   --logs DIR         Log directory (default: ~/.local/state/rag-mcp/logs)
#   --bin DIR          Directory for the rag-mcp launcher (default: ~/.local/bin)
#   --host HOST        Bind address (default: 127.0.0.1)
#   --port PORT        Port (default: 8080)
#   --system           System-wide install under /opt, /etc, /var (root only)
#   --no-service       Do not install a systemd/launchd unit
#   --no-start         Do not start the service after installation
#   --install-java     Install a Java 21 runtime with the detected package manager
#   --dry-run          Print the plan without changing anything
#
# Environment:
#   RAG_MCP_VERSION, RAG_MCP_BASE_URL, RAG_MCP_REPO, JAVA_HOME
set -euo pipefail
umask 077

PROGRAM="rag-mcp"
REPO="${RAG_MCP_REPO:-dkruempe/rag-mcp}"
VERSION="${RAG_MCP_VERSION:-}"
BASE_URL="${RAG_MCP_BASE_URL:-}"
HOST="${KB_MCP_HOST:-127.0.0.1}"
PORT="${KB_MCP_PORT:-8080}"
PREFIX=""
CONFIG_DIR=""
DATA_DIR=""
LOG_DIR=""
BIN_DIR=""
SYSTEM=false
INSTALL_SERVICE=true
START_AFTER=true
INSTALL_JAVA=false
DRY_RUN=false
SERVICE_USER="rag-mcp"

say() { printf '%s\n' "$*"; }
info() { printf '%s: %s\n' "$PROGRAM" "$*"; }
warn() { printf '%s: WARNING: %s\n' "$PROGRAM" "$*" >&2; }
die() { printf '%s: ERROR: %s\n' "$PROGRAM" "$*" >&2; exit 1; }

usage() {
    cat <<'USAGE'
Usage: install.sh [options]

  --version V        Release to install (default: latest GitHub release)
  --prefix DIR       Program root (default: ~/.local/share/rag-mcp)
  --config DIR       Configuration directory (default: ~/.config/rag-mcp)
  --data DIR         Knowledge base home (default: <prefix>/data)
  --logs DIR         Log directory (default: ~/.local/state/rag-mcp/logs)
  --bin DIR          Directory for the rag-mcp launcher (default: ~/.local/bin)
  --host HOST        Bind address (default: 127.0.0.1)
  --port PORT        Port (default: 8080)
  --system           System-wide install under /opt, /etc, /var (root only)
  --no-service       Do not install a systemd/launchd unit
  --no-start         Do not start the service after installation
  --install-java     Install a Java 21 runtime with the package manager
  --dry-run          Print the plan without changing anything
USAGE
}

while [ $# -gt 0 ]; do
    case "$1" in
        --version) [ $# -ge 2 ] || die "--version needs a value"; VERSION="$2"; shift 2 ;;
        --version=*) VERSION="${1#*=}"; shift ;;
        --prefix) [ $# -ge 2 ] || die "--prefix needs a value"; PREFIX="$2"; shift 2 ;;
        --prefix=*) PREFIX="${1#*=}"; shift ;;
        --config) [ $# -ge 2 ] || die "--config needs a value"; CONFIG_DIR="$2"; shift 2 ;;
        --config=*) CONFIG_DIR="${1#*=}"; shift ;;
        --data) [ $# -ge 2 ] || die "--data needs a value"; DATA_DIR="$2"; shift 2 ;;
        --data=*) DATA_DIR="${1#*=}"; shift ;;
        --logs) [ $# -ge 2 ] || die "--logs needs a value"; LOG_DIR="$2"; shift 2 ;;
        --logs=*) LOG_DIR="${1#*=}"; shift ;;
        --bin) [ $# -ge 2 ] || die "--bin needs a value"; BIN_DIR="$2"; shift 2 ;;
        --bin=*) BIN_DIR="${1#*=}"; shift ;;
        --host) [ $# -ge 2 ] || die "--host needs a value"; HOST="$2"; shift 2 ;;
        --host=*) HOST="${1#*=}"; shift ;;
        --port) [ $# -ge 2 ] || die "--port needs a value"; PORT="$2"; shift 2 ;;
        --port=*) PORT="${1#*=}"; shift ;;
        --system) SYSTEM=true; shift ;;
        --no-service) INSTALL_SERVICE=false; shift ;;
        --no-start) START_AFTER=false; shift ;;
        --install-java) INSTALL_JAVA=true; shift ;;
        --dry-run) DRY_RUN=true; shift ;;
        -h|--help) usage; exit 0 ;;
        *) die "unknown option: $1 (try --help)" ;;
    esac
done

# --- platform and defaults -------------------------------------------------

detect_platform() {
    local os arch
    os="${RAG_MCP_TEST_OS:-$(uname -s 2>/dev/null || true)}"
    arch="${RAG_MCP_TEST_ARCH:-$(uname -m 2>/dev/null || true)}"
    case "$os" in
        Linux) OS=linux ;;
        Darwin) OS=macos ;;
        *) die "unsupported operating system '${os:-unknown}'. Linux and macOS are supported; use Docker on other systems." ;;
    esac
    case "$arch" in
        x86_64|amd64) ARCH=x86_64 ;;
        arm64|aarch64) ARCH=arm64 ;;
        *) die "unsupported CPU architecture '${arch:-unknown}'. The jar is portable, but the installer only tests x86_64 and arm64." ;;
    esac
}

ensure_root() {
    [ "$(id -u)" = "0" ] || die "--system requires root (use sudo)"
}

apply_defaults() {
    if [ "$SYSTEM" = "true" ]; then
        [ "$DRY_RUN" = "true" ] || ensure_root
        [ "$OS" = "linux" ] || die "--system is supported on Linux only; use a per-user install on macOS"
        PREFIX="${PREFIX:-/opt/rag-mcp}"
        CONFIG_DIR="${CONFIG_DIR:-/etc/rag-mcp}"
        DATA_DIR="${DATA_DIR:-/var/lib/rag-mcp}"
        LOG_DIR="${LOG_DIR:-/var/log/rag-mcp}"
        BIN_DIR="${BIN_DIR:-/usr/local/bin}"
    else
        local base="${XDG_DATA_HOME:-$HOME/.local/share}"
        local config_base="${XDG_CONFIG_HOME:-$HOME/.config}"
        local state_base="${XDG_STATE_HOME:-$HOME/.local/state}"
        PREFIX="${PREFIX:-$base/rag-mcp}"
        CONFIG_DIR="${CONFIG_DIR:-$config_base/rag-mcp}"
        DATA_DIR="${DATA_DIR:-$PREFIX/data}"
        LOG_DIR="${LOG_DIR:-$state_base/rag-mcp/logs}"
        BIN_DIR="${BIN_DIR:-$HOME/.local/bin}"
    fi
    export PREFIX CONFIG_DIR DATA_DIR LOG_DIR BIN_DIR
}

# --- Java ------------------------------------------------------------------

java_major() {
    local java="$1" version major
    version="$("$java" -version 2>&1 | awk -F'"' '/version/ {print $2; exit}')"
    major="${version%%.*}"
    if [ "$major" = "1" ]; then
        major="$(printf '%s' "$version" | cut -d. -f2)"
    fi
    printf '%s' "${major:-0}"
}

find_java() {
    if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
        printf '%s' "$JAVA_HOME/bin/java"
    elif command -v java >/dev/null 2>&1; then
        command -v java
    else
        printf '%s' ""
    fi
}

java_install_hint() {
    case "$OS" in
        linux)
            if command -v apt-get >/dev/null 2>&1; then
                say "  sudo apt-get update && sudo apt-get install -y openjdk-21-jre-headless"
            elif command -v dnf >/dev/null 2>&1; then
                say "  sudo dnf install -y java-21-openjdk-headless"
            elif command -v zypper >/dev/null 2>&1; then
                say "  sudo zypper install -y java-21-openjdk-headless"
            elif command -v pacman >/dev/null 2>&1; then
                say "  sudo pacman -S --needed jre21-openjdk-headless"
            else
                say "  install a Java 21 runtime (JRE headless) with your package manager"
            fi
            ;;
        macos)
            say "  brew install --cask temurin@21   # or: brew install openjdk@21"
            ;;
    esac
}

install_java_package() {
    info "installing Java 21 with the detected package manager"
    case "$OS" in
        linux)
            if command -v apt-get >/dev/null 2>&1; then
                if [ "$(id -u)" = "0" ]; then
                    apt-get update && apt-get install -y openjdk-21-jre-headless
                else
                    sudo apt-get update && sudo apt-get install -y openjdk-21-jre-headless
                fi
            elif command -v dnf >/dev/null 2>&1; then
                sudo dnf install -y java-21-openjdk-headless
            elif command -v zypper >/dev/null 2>&1; then
                sudo zypper install -y java-21-openjdk-headless
            elif command -v pacman >/dev/null 2>&1; then
                sudo pacman -S --needed jre21-openjdk-headless
            else
                die "no supported package manager found; install Java 21 manually"
            fi
            ;;
        macos)
            command -v brew >/dev/null 2>&1 || die "Homebrew is required for --install-java on macOS"
            brew install --cask temurin@21 || brew install openjdk@21
            ;;
    esac
}

check_java() {
    local java major
    java="$(find_java)"
    if [ -z "$java" ]; then
        if [ "$INSTALL_JAVA" = "true" ]; then
            install_java_package
            java="$(find_java)"
        fi
        if [ -z "$java" ]; then
            warn "no Java runtime found; Java 21 is required."
            java_install_hint
            die "install Java 21 and re-run the installer (or pass --install-java)"
        fi
    fi
    major="$(java_major "$java")"
    if [ "${major:-0}" -lt 21 ] 2>/dev/null; then
        if [ "$INSTALL_JAVA" = "true" ]; then
            install_java_package
            java="$(find_java)"
            major="$(java_major "$java")"
        fi
        if [ "${major:-0}" -lt 21 ] 2>/dev/null; then
            warn "Java 21 or newer is required; found $java (major ${major:-unknown})."
            java_install_hint
            die "upgrade Java and re-run the installer (or pass --install-java)"
        fi
    fi
    JAVA_BIN="$java"
    info "java: $JAVA_BIN ($("$JAVA_BIN" -version 2>&1 | head -n1))"
}

# --- release ---------------------------------------------------------------

download() {
    local url="$1" target="$2"
    if command -v curl >/dev/null 2>&1; then
        curl -fsSL --retry 3 --connect-timeout 15 -o "$target" "$url"
    elif command -v wget >/dev/null 2>&1; then
        wget -q -O "$target" "$url"
    else
        die "curl or wget is required"
    fi
}

download_stdout() {
    local url="$1"
    if command -v curl >/dev/null 2>&1; then
        curl -fsSL --retry 3 --connect-timeout 15 "$url"
    elif command -v wget >/dev/null 2>&1; then
        wget -q -O - "$url"
    else
        return 1
    fi
}

release_has_archive() {
    local version="$1"
    local url
    url="$(release_base "$version")/kb-$version.tar.gz"
    if command -v curl >/dev/null 2>&1; then
        curl -fsIL --max-time 15 "$url" >/dev/null 2>&1
    elif command -v wget >/dev/null 2>&1; then
        wget --spider -q -T 15 "$url" >/dev/null 2>&1
    else
        return 1
    fi
}

resolve_version() {
    if [ -n "$VERSION" ]; then
        printf '%s' "${VERSION#v}"
        return
    fi
    local body tags
    body="$(download_stdout "https://api.github.com/repos/$REPO/releases?per_page=30")" \
        || die "cannot query releases; set --version"
    tags="$(printf '%s' "$body" \
        | sed -n 's/.*"tag_name"[[:space:]]*:[[:space:]]*"v\{0,1\}\([^"]*\)".*/\1/p')"
    [ -n "$tags" ] || die "no release found; set --version"
    # Pick the newest stable release that actually contains installer assets.
    # v0.1.0 predates the tarball, so the plain "latest" endpoint is not enough.
    while IFS= read -r tag; do
        case "$tag" in
            *[!0-9.]*|"") continue ;;
        esac
        if release_has_archive "$tag"; then
            printf '%s' "$tag"
            return
        fi
    done <<EOF
$tags
EOF
    die "no published release contains kb-<version>.tar.gz; publish a release with the installer first"
}

release_base() {
    if [ -n "$BASE_URL" ]; then
        printf '%s' "${BASE_URL%/}"
    else
        printf 'https://github.com/%s/releases/download/v%s' "$REPO" "$VERSION"
    fi
}

sha256_verify() {
    local file="$1" expected="$2" actual=""
    if command -v sha256sum >/dev/null 2>&1; then
        actual="$(sha256sum "$file" | awk '{print $1}')"
    elif command -v shasum >/dev/null 2>&1; then
        actual="$(shasum -a 256 "$file" | awk '{print $1}')"
    elif command -v openssl >/dev/null 2>&1; then
        actual="$(openssl dgst -sha256 "$file" | sed 's/^.*= //')"
    else
        die "no SHA-256 tool found (sha256sum, shasum or openssl)"
    fi
    [ "$actual" = "$expected" ] \
        || die "SHA-256 mismatch for $(basename "$file") (expected $expected, got $actual)"
}

csv_quote() {
    # install.env is shell syntax; single quotes protect spaces and '$'.
    printf "'%s'" "$(printf '%s' "$1" | sed "s/'/'\\\\''/g")"
}

write_install_env() {
    local target="$CONFIG_DIR/install.env"
    {
        printf 'RAG_MCP_VERSION=%s\n' "$(csv_quote "$VERSION")"
        printf 'RAG_MCP_APP_ROOT=%s\n' "$(csv_quote "$PREFIX")"
        printf 'RAG_MCP_DATA_DIR=%s\n' "$(csv_quote "$DATA_DIR")"
        printf 'RAG_MCP_LOG_DIR=%s\n' "$(csv_quote "$LOG_DIR")"
        printf 'RAG_MCP_CONFIG_DIR=%s\n' "$(csv_quote "$CONFIG_DIR")"
        printf 'RAG_MCP_HOST=%s\n' "$(csv_quote "$HOST")"
        printf 'RAG_MCP_PORT=%s\n' "$(csv_quote "$PORT")"
        printf 'RAG_MCP_SYSTEM=%s\n' "$(csv_quote "$SYSTEM")"
        printf 'RAG_MCP_REPO=%s\n' "$(csv_quote "$REPO")"
    } > "$target.tmp"
    chmod 0600 "$target.tmp"
    mv -f "$target.tmp" "$target"
    local app_env="$PREFIX/.install.env.$$"
    cp "$target" "$app_env"
    chmod 0600 "$app_env"
    mv -f "$app_env" "$PREFIX/install.env"
}

generate_token() {
    if [ -f "$CONFIG_DIR/mcp-token" ]; then
        info "keeping the existing MCP token"
        return
    fi
    local token=""
    if command -v openssl >/dev/null 2>&1; then
        token="$(openssl rand -base64 32 | tr -d '\r\n=' | cut -c1-43)"
    fi
    if [ -z "$token" ] && [ -r /dev/urandom ]; then
        token="$(head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n')"
    fi
    [ -n "$token" ] || die "cannot generate an MCP token (no openssl and no /dev/urandom)"
    printf '%s\n' "$token" > "$CONFIG_DIR/mcp-token"
    chmod 0600 "$CONFIG_DIR/mcp-token"
    info "generated an MCP bearer token (rag-mcp config token)"
}

write_mcp_env() {
    local token
    token="$(tr -d '\r\n' < "$CONFIG_DIR/mcp-token")"
    printf "KB_MCP_TOKEN=%s\n" "$(csv_quote "$token")" > "$CONFIG_DIR/mcp.env"
    chmod 0600 "$CONFIG_DIR/mcp.env"
}

init_home() {
    local jar="$PREFIX/current/kb.jar"
    info "initialising data and configuration"
    if ! "$JAVA_BIN" -jar "$jar" --kb.home="$DATA_DIR" --kb.mode=init \
            --kb.mcp.host="$HOST" --kb.mcp.port="$PORT" >/dev/null; then
        warn "init failed; the previous installation is unchanged"
        return 1
    fi
    if [ -f "$DATA_DIR/application.yml" ]; then
        if [ -f "$CONFIG_DIR/application.yml" ]; then
            # The existing configuration wins; init's template is discarded.
            rm -f "$DATA_DIR/application.yml"
        else
            mv "$DATA_DIR/application.yml" "$CONFIG_DIR/application.yml" || return 1
        fi
    fi
    if [ ! -f "$CONFIG_DIR/application.yml" ]; then
        warn "configuration was not created in $CONFIG_DIR"
        return 1
    fi
    return 0
}

write_service() {
    [ "$INSTALL_SERVICE" = "true" ] || { info "skipping service installation (--no-service)"; return; }
    local launcher="$BIN_DIR/rag-mcp"
    if [ "$OS" = "linux" ] && command -v systemctl >/dev/null 2>&1; then
        local unit
        if [ "$SYSTEM" = "true" ]; then
            unit="/etc/systemd/system/rag-mcp.service"
        else
            unit="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user/rag-mcp.service"
        fi
        mkdir -p "$(dirname "$unit")"
        {
            printf '[Unit]\nDescription=rag-mcp local knowledge base\nAfter=network-online.target\n\n'
            printf '[Service]\nType=simple\n'
            if [ "$SYSTEM" = "true" ]; then
                printf 'User=%s\nGroup=%s\n' "$SERVICE_USER" "$SERVICE_USER"
            fi
            printf 'Environment=RAG_MCP_CONFIG_DIR=%s\n' "$CONFIG_DIR"
            printf 'Environment=KB_HOME=%s\n' "$DATA_DIR"
            printf 'Environment=KB_LOG_FILE=%s/kb.log\n' "$LOG_DIR"
            printf 'EnvironmentFile=-%s/mcp.env\n' "$CONFIG_DIR"
            if [ -n "${JAVA_HOME:-}" ]; then
                printf 'Environment=JAVA_HOME=%s\n' "$JAVA_HOME"
            fi
            printf 'ExecStart=%s __serve\n' "$launcher"
            printf 'WorkingDirectory=%s\n' "$DATA_DIR"
            printf 'Restart=on-failure\nRestartSec=3\n'
            printf 'NoNewPrivileges=true\n'
            # PrivateTmp hides /tmp from the unit. A prefix under /tmp (tests,
            # containers) would then be unreachable, so keep it only for normal paths.
            local private_tmp=true
            case "$PREFIX $DATA_DIR $LOG_DIR $CONFIG_DIR" in
                *"/tmp/"*) private_tmp=false ;;
            esac
            printf 'PrivateTmp=%s\n' "$private_tmp"
            # With a private /tmp, strict protects the rest of the filesystem.
            # A prefix under /tmp needs a writable /tmp (Tomcat), so use full
            # (still read-only /usr, /boot, /etc) instead of strict.
            if [ "$private_tmp" = "true" ]; then
                printf 'ProtectSystem=strict\n'
            else
                printf 'ProtectSystem=full\n'
            fi
            printf 'ReadWritePaths=%s %s\n' "$DATA_DIR" "$LOG_DIR"
            if [ "$SYSTEM" = "true" ]; then
                printf '\n[Install]\nWantedBy=multi-user.target\n'
            else
                printf '\n[Install]\nWantedBy=default.target\n'
            fi
        } > "$unit"
        chmod 0644 "$unit"
        if [ "$SYSTEM" = "true" ]; then
            systemctl daemon-reload || warn "systemctl daemon-reload failed"
            systemctl enable rag-mcp >/dev/null 2>&1 || warn "could not enable rag-mcp.service"
        else
            systemctl --user daemon-reload >/dev/null 2>&1 || warn "systemctl --user is unavailable; start manually with rag-mcp start"
            systemctl --user enable rag-mcp >/dev/null 2>&1 || warn "could not enable the user service; start manually with rag-mcp start"
        fi
        info "installed systemd unit $unit"
        return
    fi
    if [ "$OS" = "macos" ]; then
        local plist="$HOME/Library/LaunchAgents/dev.dkruempe.rag-mcp.plist"
        mkdir -p "$(dirname "$plist")"
        cat > "$plist" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>dev.dkruempe.rag-mcp</string>
  <key>ProgramArguments</key>
  <array><string>$launcher</string><string>__serve</string></array>
  <key>EnvironmentVariables</key>
  <dict>
    <key>RAG_MCP_CONFIG_DIR</key><string>$CONFIG_DIR</string>
    <key>KB_HOME</key><string>$DATA_DIR</string>
    <key>KB_LOG_FILE</key><string>$LOG_DIR/kb.log</string>
  </dict>
  <key>WorkingDirectory</key><string>$DATA_DIR</string>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
  <key>StandardOutPath</key><string>$LOG_DIR/console.log</string>
  <key>StandardErrorPath</key><string>$LOG_DIR/console.log</string>
</dict>
</plist>
EOF
        chmod 0644 "$plist"
        info "installed LaunchAgent $plist"
        return
    fi
    warn "no supported service manager found; use 'rag-mcp start' for a background process"
}

chown_install() {
    [ "$SYSTEM" = "true" ] || return 0
    chown -R "$SERVICE_USER:$SERVICE_USER" "$DATA_DIR" "$LOG_DIR" 2>/dev/null \
        || warn "could not chown $DATA_DIR/$LOG_DIR to $SERVICE_USER"
    # Program files stay root-owned and read-only for the service: an RCE in the
    # service must not be able to rewrite its own jar or install.env.
    local current
    current="$(readlink "$PREFIX/current" 2>/dev/null || true)"
    if [ -n "$current" ]; then
        chown -R root:root "$PREFIX/$current" 2>/dev/null || true
        chmod 0755 "$PREFIX/$current" "$PREFIX/$current/bin" 2>/dev/null || true
        chmod 0644 "$PREFIX/$current/kb.jar" 2>/dev/null || true
    fi
    chown root:root "$PREFIX" "$PREFIX/versions" "$PREFIX/install.env" 2>/dev/null || true
    chmod 0755 "$PREFIX" "$PREFIX/versions" 2>/dev/null || true
    chmod 0600 "$PREFIX/install.env" 2>/dev/null || true
    # The service reads application.yml, so its group gets read access. The token,
    # install.env and mcp.env stay root-only; systemd reads EnvironmentFile as root
    # before dropping to the service user.
    chown root:"$SERVICE_USER" "$CONFIG_DIR" 2>/dev/null || true
    chmod 0750 "$CONFIG_DIR" 2>/dev/null || true
    if [ -f "$CONFIG_DIR/application.yml" ]; then
        chown root:"$SERVICE_USER" "$CONFIG_DIR/application.yml" 2>/dev/null || true
        chmod 0640 "$CONFIG_DIR/application.yml" 2>/dev/null || true
    fi
    # install.env holds paths, not secrets; the service must read it. mcp.env and
    # the token stay root-only and are read by systemd before dropping privileges.
    chown root:"$SERVICE_USER" "$CONFIG_DIR/install.env" 2>/dev/null || true
    chmod 0640 "$CONFIG_DIR/install.env" 2>/dev/null || true
    chown root:root "$CONFIG_DIR/mcp.env" "$CONFIG_DIR/mcp-token" 2>/dev/null || true
    chmod 0600 "$CONFIG_DIR/mcp.env" "$CONFIG_DIR/mcp-token" 2>/dev/null || true
}

create_system_user() {
    [ "$SYSTEM" = "true" ] || return 0
    if id "$SERVICE_USER" >/dev/null 2>&1; then
        return
    fi
    if command -v useradd >/dev/null 2>&1; then
        if command -v getent >/dev/null 2>&1 && ! getent group "$SERVICE_USER" >/dev/null 2>&1; then
            groupadd --system "$SERVICE_USER" 2>/dev/null || true
        fi
        useradd --system --gid "$SERVICE_USER" --home-dir "$DATA_DIR" \
            --shell /usr/sbin/nologin "$SERVICE_USER" \
            || die "could not create the system user $SERVICE_USER"
        info "created system user $SERVICE_USER"
    else
        die "system install needs useradd to create $SERVICE_USER"
    fi
}

# --- main ------------------------------------------------------------------

absolutize() {
    case "$1" in
        /*) printf '%s' "$1" ;;
        *) printf '%s/%s' "$PWD" "$1" ;;
    esac
}

detect_platform
apply_defaults
PREFIX="$(absolutize "$PREFIX")"
CONFIG_DIR="$(absolutize "$CONFIG_DIR")"
DATA_DIR="$(absolutize "$DATA_DIR")"
LOG_DIR="$(absolutize "$LOG_DIR")"
BIN_DIR="$(absolutize "$BIN_DIR")"
export PREFIX CONFIG_DIR DATA_DIR LOG_DIR BIN_DIR

say ""
say "rag-mcp installer"
say "  version: ${VERSION:-latest}"
say "  system:  $OS/$ARCH"
say "  app:     $PREFIX"
say "  config:  $CONFIG_DIR"
say "  data:    $DATA_DIR"
say "  logs:    $LOG_DIR"
say "  bin:     $BIN_DIR"
say ""

if [ "$DRY_RUN" = "true" ]; then
    info "dry run: no changes made"
    exit 0
fi

check_java
VERSION="$(resolve_version)"
if ! [[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    die "invalid release version '$VERSION' (expected X.Y.Z)"
fi

create_system_user
mkdir -p "$PREFIX/versions" "$CONFIG_DIR" "$DATA_DIR" "$LOG_DIR" "$BIN_DIR"
chmod 0700 "$CONFIG_DIR" "$DATA_DIR" "$LOG_DIR"
chmod 0755 "$PREFIX" "$BIN_DIR"

WORK="$(mktemp -d "${TMPDIR:-/tmp}/rag-mcp-install.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT

BASE="$(release_base)"
ARCHIVE="$WORK/kb-$VERSION.tar.gz"
info "downloading $BASE/kb-$VERSION.tar.gz"
download "$BASE/kb-$VERSION.tar.gz" "$ARCHIVE" \
    || die "download failed: $BASE/kb-$VERSION.tar.gz (release $VERSION may predate the installer)"
download "$BASE/kb-$VERSION.tar.gz.sha256" "$WORK/release.sha256" \
    || die "checksum file missing: $BASE/kb-$VERSION.tar.gz.sha256"
CHECKSUM="$(awk '{print $1}' "$WORK/release.sha256" | head -n1)"
sha256_verify "$ARCHIVE" "$CHECKSUM"
if [ -n "${RAG_MCP_SHA256:-}" ]; then
    sha256_verify "$ARCHIVE" "$RAG_MCP_SHA256"
fi
case "$BASE" in
    http://*) warn "release base uses plain HTTP: $BASE" ;;
esac
# Reject absolute or parent-relative members and links before extraction. The
# checksum authenticates the release owner's artifact, but the mirror can still
# be wrong or hostile.
if tar -tzf "$ARCHIVE" | grep -Eq '(^/|(^|/)\.\.(/|$)|\.\.$)'; then
    die "release archive contains an unsafe path"
fi
if tar -tvzf "$ARCHIVE" | grep -Eq '^[lh]'; then
    die "release archive contains a link"
fi
if tar --version 2>/dev/null | grep -q 'GNU tar'; then
    tar -xzf "$ARCHIVE" -C "$WORK" --no-same-owner --no-same-permissions \
        || die "cannot extract $ARCHIVE"
else
    tar -xzf "$ARCHIVE" -C "$WORK" || die "cannot extract $ARCHIVE"
fi
EXTRACTED="$WORK/kb-$VERSION"
if find "$EXTRACTED" -type l | grep -q .; then
    die "release archive contains symbolic links"
fi
[ -f "$EXTRACTED/kb.jar" ] && [ -f "$EXTRACTED/bin/rag-mcp" ] \
    || die "release archive is incomplete (kb.jar or bin/rag-mcp missing)"
chmod 0755 "$EXTRACTED/bin/rag-mcp"
chmod 0644 "$EXTRACTED/kb.jar"

WAS_RUNNING=false
if [ -x "$BIN_DIR/rag-mcp" ]; then
    STATUS_OUT="$("$BIN_DIR/rag-mcp" status 2>/dev/null || true)"
    case "$STATUS_OUT" in
        *"service: active"*|*"process: running"*)
            WAS_RUNNING=true
            info "stopping the running installation before replacing program files"
            "$BIN_DIR/rag-mcp" stop >/dev/null 2>&1 \
                || die "could not stop the running installation; refusing to replace live program files"
            ;;
    esac
fi

TARGET="$PREFIX/versions/$VERSION"
if [ -d "$TARGET" ]; then
    info "version $VERSION is already installed; replacing its program files"
    rm -rf "$TARGET"
fi
mv "$EXTRACTED" "$TARGET"

PREVIOUS=""
if [ -L "$PREFIX/current" ]; then
    PREVIOUS="$(readlink "$PREFIX/current")"
fi
ln -sfn "versions/$VERSION" "$PREFIX/current"
ln -sfn "$PREFIX/current/bin/rag-mcp" "$BIN_DIR/rag-mcp"

if ! init_home; then
    if [ -n "$PREVIOUS" ]; then
        ln -sfn "$PREVIOUS" "$PREFIX/current"
    fi
    die "initialisation failed; the previous installation is unchanged"
fi
if ! generate_token || ! write_mcp_env || ! write_install_env; then
    if [ -n "$PREVIOUS" ]; then
        ln -sfn "$PREVIOUS" "$PREFIX/current"
    fi
    die "could not write configuration; the previous installation is unchanged"
fi
chown_install

if [ "$START_AFTER" = "true" ] || [ "$WAS_RUNNING" = "true" ]; then
    write_service
    info "starting rag-mcp"
    if "$BIN_DIR/rag-mcp" start; then
        info "installation OK: http://$HOST:$PORT/"
    else
        warn "the service did not become healthy; run '$BIN_DIR/rag-mcp doctor' and '$BIN_DIR/rag-mcp logs'"
        warn "the installation itself is complete; start it with '$BIN_DIR/rag-mcp start'"
        exit 1
    fi
else
    write_service
    info "installation OK (not started, --no-start)"
fi

say ""
say "Next steps"
say "  command:  $BIN_DIR/rag-mcp"
say "  status:   $BIN_DIR/rag-mcp status"
say "  config:   $CONFIG_DIR/application.yml"
say "  token:    $BIN_DIR/rag-mcp config token"
say "  open:     http://$HOST:$PORT/"
say "  clients:  $BIN_DIR/rag-mcp connect"
say ""
say "Add your documents to $DATA_DIR and run '$BIN_DIR/rag-mcp ingest'."
case ":$PATH:" in
    *":$BIN_DIR:"*) ;;
    *) warn "$BIN_DIR is not on PATH; add it or call the launcher by its full path." ;;
esac
