# Multi-stage production build for Signatory Backend (Java 21 + Spring Boot 3.4)
FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S signatory && adduser -S signatory -G signatory \
    && mkdir -p /app/storage && chown -R signatory:signatory /app

COPY --from=build /app/target/*.jar app.jar
USER signatory

ENV SPRING_PROFILES_ACTIVE=prod \
    SERVER_PORT=8080 \
    STORAGE_DIR=/app/storage

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=40s --retries=3 \
    CMD wget -qO- http://127.0.0.1:${SERVER_PORT}/actuator/health || exit 1

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-Djava.security.egd=file:/dev/./urandom", "-jar", "/app/app.jar"]
