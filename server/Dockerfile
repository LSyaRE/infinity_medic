# The central server (F2 T3, D3): `docker compose -f deploy/docker-compose.yml up -d --build` from the repository.
# Build context: the repository root (see .dockerignore).

# 1. The fat jar. Configuring the build needs no Android SDK; iOS targets are skipped on Linux.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY . .
RUN ./gradlew --no-daemon --no-configuration-cache :server:buildFatJar

# 2. The runtime: JRE only, no root.
FROM eclipse-temurin:21-jre
# curl for the health check only.
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/* \
    && useradd --uid 10001 --create-home --shell /usr/sbin/nologin clinic
COPY --from=build /src/server/build/libs/server-all.jar /app/server.jar

USER clinic
# Listens on the Docker network only; Caddy (or the tunnel) is the only way in, and it sets X-Forwarded-For.
ENV HOST=0.0.0.0 TRUST_PROXY=true
EXPOSE 9090
# No VOLUME: the data lives in PostgreSQL (A07).
HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=3 \
    CMD curl -fsS http://127.0.0.1:9090/health/ready || exit 1

# `docker compose run --rm server verify-restore <jdbcUrl>` and `adopt-restore …` pass their arguments here (A07, F2 T5).
ENTRYPOINT ["java", "-jar", "/app/server.jar"]
