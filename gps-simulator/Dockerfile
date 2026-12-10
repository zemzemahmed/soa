# ── Stage 1 : build ──────────────────────────────────────────────
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /workspace

COPY pom.xml ./
COPY flotte-service/pom.xml flotte-service/pom.xml
COPY gps-simulator/pom.xml gps-simulator/pom.xml
COPY reservation-grpc-client/pom.xml reservation-grpc-client/pom.xml
COPY flotte-service/src/main/proto flotte-service/src/main/proto
COPY gps-simulator/src gps-simulator/src

RUN mvn -B -pl gps-simulator -am -DskipTests package

# ── Stage 2 : runtime ───────────────────────────────────────────
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN groupadd --system appuser && useradd --system --gid appuser appuser
COPY --from=build /workspace/gps-simulator/target/gps-simulator-*.jar /app/app.jar
COPY --from=build /workspace/gps-simulator/target/libs /app/libs
COPY gps-simulator/src/main/resources/sample-tunisia-route.gpx /app/routes/sample-tunisia-route.gpx
RUN chown -R appuser:appuser /app

USER appuser

ENV FLOTTE_HOST=flotte-service \
    FLOTTE_PORT=9090 \
    GPS_VEHICLES=VH-102 \
    GPS_COUNT=15 \
    GPS_INTERVAL_MS=1000

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
