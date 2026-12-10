# syntax=docker/dockerfile:1

# Frontend stage: Node is build-only and never reaches the runtime image.
FROM node:24-bookworm-slim AS frontend
WORKDIR /workspace/frontend

COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund

COPY frontend ./
RUN npm run build

# Build stage: keep the Maven/JDK toolchain out of the runtime image.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

# Resolve dependencies in their own layer so source-only changes stay fast.
COPY pom.xml ./
RUN mvn -B -ntp -DskipTests dependency:go-offline

COPY src ./src
# Reuse the frontend stage output; npm itself is not installed in this image.
COPY --from=frontend /workspace/frontend/dist ./frontend/dist
RUN mvn -B -ntp -DskipTests -Pfrontend -Dfrontend.npm.skip=true package

# Runtime stage: JRE only, non-root, single writable data volume.
FROM eclipse-temurin:21-jre

ARG KB_UID=10001
ARG KB_GID=10001
# The build context does not contain .git. CI must pass these build args so
# /actuator/info, kb_health and kb_stats can name the deployed commit.
ARG KB_BUILD_SHA=unknown
ARG KB_BUILD_DIRTY=unknown
ARG KB_BUILD_BRANCH=unknown
ARG KB_BUILD_TIME=unknown

# The Temurin JRE image has no curl/wget; install curl for the healthcheck.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ca-certificates \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid "${KB_GID}" kb \
    && useradd --uid "${KB_UID}" --gid kb --create-home --home-dir /home/kb --shell /usr/sbin/nologin kb \
    && install -d -o kb -g kb /app /data

WORKDIR /app

COPY --from=build --chown=kb:kb /workspace/target/kb.jar /app/kb.jar
COPY --chown=kb:kb docker/entrypoint.sh /usr/local/bin/kb-entrypoint
RUN chmod 0755 /usr/local/bin/kb-entrypoint

ENV KB_HOME=/data \
    KB_MODE=serve \
    KB_BUILD_SHA="${KB_BUILD_SHA}" \
    KB_BUILD_DIRTY="${KB_BUILD_DIRTY}" \
    KB_BUILD_BRANCH="${KB_BUILD_BRANCH}" \
    KB_BUILD_TIME="${KB_BUILD_TIME}" \
    JAVA_OPTS="-Xms512m -Xmx3g -XX:+UseG1GC"

USER kb:kb

VOLUME ["/data"]
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=5 \
    CMD curl -fsS http://127.0.0.1:8080/actuator/health || exit 1

ENTRYPOINT ["/usr/local/bin/kb-entrypoint"]
