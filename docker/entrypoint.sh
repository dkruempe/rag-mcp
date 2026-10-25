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
for dir in derby h2 lucene raw logs backup models; do
    mkdir -p "${KB_HOME}/${dir}"
done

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

# Intentional word splitting: JAVA_OPTS is a space-separated JVM option list.
# shellcheck disable=SC2086
exec java ${JAVA_OPTS} -jar /app/kb.jar "$@"
