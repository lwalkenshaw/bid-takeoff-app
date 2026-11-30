# syntax=docker/dockerfile:1.7
# One Dockerfile for every Spring service. docker-compose.yml passes MODULE to pick which jar
# goes into the image. The build stage is identical for all of them, so Docker builds it once.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY libs libs
COPY services services
# The cache mount keeps downloaded dependencies between builds without baking them into a layer.
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre AS runtime
ARG MODULE
RUN useradd --system --create-home app
WORKDIR /app
COPY --from=build /src/services/${MODULE}/target/${MODULE}.jar app.jar
USER app
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
