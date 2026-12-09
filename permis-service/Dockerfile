# ── Stage 1 : build ──────────────────────────────────────────────
FROM eclipse-temurin:17-jdk-jammy AS build
WORKDIR /app

# Cache Maven wrapper + dependencies
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw dependency:go-offline -B

# Copy sources and build
COPY src src
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw clean package -DskipTests -B \
    && mv target/permis-service-*.jar target/app.jar

# ── Stage 2 : runtime ───────────────────────────────────────────
FROM eclipse-temurin:17-jre-jammy

RUN groupadd --system appuser && useradd --system --gid appuser appuser
WORKDIR /app

COPY --from=build /app/target/app.jar app.jar

RUN chown -R appuser:appuser /app
USER appuser

EXPOSE 8081

ENTRYPOINT ["java", "-jar", "app.jar"]
