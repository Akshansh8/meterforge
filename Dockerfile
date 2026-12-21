# syntax=docker/dockerfile:1

# ---- build: compile and package the jar (tests run in CI and locally, not here) ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
# Dependencies first, so editing source code does not re-download them.
RUN sh mvnw --batch-mode -q dependency:go-offline
COPY src src
RUN sh mvnw --batch-mode -q -DskipTests package

# ---- run: a small JRE image, not running as root ----
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build /workspace/target/*.jar app.jar
USER app
EXPOSE 8080
# Size the heap from the container's memory limit instead of the host's.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
