# syntax=docker/dockerfile:1

# Matches the version pinned in .mvn/wrapper/maven-wrapper.properties (3.9.14),
# so the image builds with the same Maven the wrapper would have fetched.
FROM maven:3.9.14-eclipse-temurin-17 AS build
WORKDIR /build

# Dependencies resolve from the POM alone, so they get their own cache layer:
# editing a controller no longer re-downloads the world.
COPY pom.xml ./
RUN mvn -B --no-transfer-progress dependency:go-offline

COPY src ./src
# Tests are the CI job's responsibility. Running them here would require a Docker
# daemon inside the build (Testcontainers) and would double the pipeline runtime.
RUN mvn -B --no-transfer-progress clean package -DskipTests


FROM eclipse-temurin:17-jre-jammy AS runtime
WORKDIR /app

# The JRE image ships without curl; it is here only for the healthcheck below.
RUN apt-get update \
 && apt-get install -y --no-install-recommends curl \
 && rm -rf /var/lib/apt/lists/*

RUN groupadd --system --gid 1001 app \
 && useradd --system --uid 1001 --gid app --no-create-home app

COPY --from=build /build/target/workflow-approval-0.0.1-SNAPSHOT.jar app.jar
USER app

EXPOSE 8081

# application.properties turns on the actuator probes and graceful shutdown, so
# readiness reports the app after Flyway has finished migrating - not merely that
# the port is open.
HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
  CMD curl -fsS http://localhost:8081/actuator/health/readiness || exit 1

# Everything environment-specific arrives as env vars, nothing is baked in:
#   SPRING_DATASOURCE_URL / _USERNAME / _PASSWORD
#   APP_JWT_SECRET                (required, no default)
#   APP_SEED_ACCOUNTS_PASSWORD    (omit to keep the seeded accounts locked)
#   APP_AI_GEMINI_API_KEY         (omit to run the Ollama-only chain)
#   APP_CORS_ALLOWED_ORIGINS
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
