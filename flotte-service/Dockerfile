# ── Stage 1 : build ──────────────────────────────────────────────
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /workspace

COPY pom.xml ./
COPY flotte-service/pom.xml flotte-service/pom.xml
COPY gps-simulator/pom.xml gps-simulator/pom.xml
COPY reservation-grpc-client/pom.xml reservation-grpc-client/pom.xml
COPY flotte-service/src flotte-service/src

RUN mvn -B -pl flotte-service -am -DskipTests package

# ── Stage 2 : runtime ───────────────────────────────────────────
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN groupadd --system appuser && useradd --system --gid appuser appuser
COPY --from=build /workspace/flotte-service/target/flotte-service-*.jar /app/app.jar
COPY --from=build /workspace/flotte-service/target/libs /app/libs
RUN chown -R appuser:appuser /app

USER appuser

ENV FLOTTE_PORT=9090 \
    FLOTTE_GRPC_BIND=0.0.0.0

EXPOSE 9090

HEALTHCHECK --interval=10s --timeout=3s --start-period=10s --retries=5 \
  CMD ["java", "-cp", "/app/app.jar", "com.locadrive.flotte.FlotteHealthCheck"]

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
