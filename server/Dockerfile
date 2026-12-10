# The central server (F2 T3, D3). Packages the fat jar built outside the image:
#   ./gradlew :server:buildFatJar && docker compose -f deploy/docker-compose.yml up -d --build
# The jar is built on the developer's machine or in CI, not here: the Gradle build also configures the Android and
# iOS modules, which would need the Android SDK inside the image.
FROM eclipse-temurin:21-jre

# curl for the health check only.
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/* \
    && useradd --uid 10001 --create-home --shell /usr/sbin/nologin clinic

COPY server/build/libs/server-all.jar /app/server.jar

USER clinic
# Listens on the Docker network only; Caddy (or the tunnel) is the only way in, and it sets X-Forwarded-For.
ENV HOST=0.0.0.0 TRUST_PROXY=true
EXPOSE 9090
# No VOLUME: the data lives in PostgreSQL (A07).
HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=3 \
    CMD curl -fsS http://127.0.0.1:9090/health/ready || exit 1

# `docker compose run --rm server verify-restore <jdbcUrl>` and `adopt-restore …` pass their arguments here (A07, F2 T5).
ENTRYPOINT ["java", "-jar", "/app/server.jar"]
