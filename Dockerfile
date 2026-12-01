# syntax=docker/dockerfile:1.7
# One Dockerfile for every Spring service. docker-compose.yml passes MODULE to pick which jar
# goes into the image. The build stage is identical for all of them, so Docker builds it once.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY libs libs
COPY services services
# The cache mount keeps downloaded dependencies between builds without baking them into a layer.
# Retries ride out the occasional dropped connection to Maven Central.
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests -Daether.connector.http.retryHandler.count=5 package

FROM eclipse-temurin:21-jre AS runtime
ARG MODULE
# Extra OS packages for the one service that needs them (PDF and OCR tools for ingestion).
ARG APT_PACKAGES=""
# Optional package mirror, for networks where the default Ubuntu archive is slow or unreachable.
ARG APT_MIRROR=""
RUN if [ -n "$APT_PACKAGES" ]; then \
      if [ -n "$APT_MIRROR" ]; then \
        sed -i -E "s#https?://(archive|security)\.ubuntu\.com/ubuntu/?#$APT_MIRROR#g" /etc/apt/sources.list.d/ubuntu.sources; \
      fi && \
      apt-get -o Acquire::Retries=5 update && apt-get -o Acquire::Retries=5 install -y --no-install-recommends $APT_PACKAGES && rm -rf /var/lib/apt/lists/*; \
    fi
RUN useradd --system --create-home app && mkdir /data && chown app /data
WORKDIR /app
COPY --from=build /src/services/${MODULE}/target/${MODULE}.jar app.jar
USER app
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
