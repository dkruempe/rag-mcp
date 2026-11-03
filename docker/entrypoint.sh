#!/usr/bin/env bash
# Container entrypoint: prepare the writable KB_HOME, then become the JVM.
set -euo pipefail

KB_HOME="${KB_HOME:-/data}"
KB_MODE="${KB_MODE:-serve}"
JAVA_OPTS="${JAVA_OPTS:--Xms512m -Xmx3g -XX:+UseG1GC}"

# CLI flags win over the environment. Resolve them before creating directories
# so --kb.home=/other also prepares the right tree.
for arg in "$@"; do
    case "${arg}" in
        --kb.home=*) KB_HOME="${arg#--kb.home=}" ;;
        --kb.mode=*) KB_MODE="${arg#--kb.mode=}" ;;
    esac
done

# Keep the layout identical to a native install. h2/ is only used when
# KB_DB_URL points at H2; Derby remains the application default.
for dir in derby h2 lucene raw logs backup models import; do
    mkdir -p "${KB_HOME}/${dir}"
done

# Normalise relative --kb.home values before they are used as a symlink target.
KB_HOME="$(cd "${KB_HOME}" && pwd)"

# Native ONNX crashes cannot be caught from Java. Keep the JVM crash log and
# any heap dump next to the application log instead of the container workdir.
# An operator-supplied flag of the same kind wins (we only add missing ones).
add_jvm_opt() {
    case " ${JAVA_OPTS} " in
        *" $1"*) ;;
        *) JAVA_OPTS="${JAVA_OPTS} $1" ;;
    esac
}
add_jvm_opt "-XX:ErrorFile=${KB_HOME}/logs/hs_err_pid%p.log"
add_jvm_opt "-XX:+HeapDumpOnOutOfMemoryError"
add_jvm_opt "-XX:HeapDumpPath=${KB_HOME}/logs"

# Compatibility for source baseUris imported from a development checkout:
# ./data/ibm/db2 would otherwise resolve to /app/data/ibm/db2. The container
# workdir is /app, so map /app/data to the real KB_HOME. Explicit absolute
# source paths such as /data/ibm/db2 or /documents/ibm/db2 keep working.
if [[ ! -e /app/data ]]; then
    ln -sfn "${KB_HOME}" /app/data
fi

export KB_HOME KB_MODE

# H2 is optional. Without KB_DB_URL the application keeps its configured
# default (Derby). An empty variable is unset so it cannot override that
# default with a blank JDBC URL.
if [[ -z "${KB_DB_URL:-}" ]]; then
    unset KB_DB_URL
    effective_db="jdbc:derby:${KB_HOME}/derby/kb;create=true"
else
    effective_db="${KB_DB_URL}"
fi

# KB_LOG_DB_URL=false silences this startup line.
if [[ "${KB_LOG_DB_URL:-true}" != "false" ]]; then
    echo "kb: home=${KB_HOME} mode=${KB_MODE} db=${effective_db}" >&2
fi

# A bundle uploaded through /admin/import is only marked as pending. The swap
# runs here, before the JVM opens Derby, and the previous database stays under
# backup/pre-import-*. Rebuild Lucene after a successful swap; if that fails,
# serve still starts and /actuator/health reports the drift.
if [[ -f "${KB_HOME}/import/pending.json" ]]; then
    echo "kb: pending database import found; applying before startup" >&2
    # Intentional word splitting: JAVA_OPTS is a space-separated JVM option list.
    # shellcheck disable=SC2086
    if java ${JAVA_OPTS} -jar /app/kb.jar --kb.home="${KB_HOME}" --kb.mode=apply-import; then
        echo "kb: import applied; rebuilding Lucene" >&2
        # shellcheck disable=SC2086
        java ${JAVA_OPTS} -jar /app/kb.jar --kb.home="${KB_HOME}" --kb.mode=rebuild-index \
            || echo "kb: rebuild failed; starting serve with a degraded index" >&2
    else
        echo "kb: import failed; starting with the previous database" >&2
    fi
fi

# Intentional word splitting: JAVA_OPTS is a space-separated JVM option list.
# shellcheck disable=SC2086
exec java ${JAVA_OPTS} -jar /app/kb.jar "$@"
