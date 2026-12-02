# Stage 1: Build
FROM maven:3.9.9-eclipse-temurin-17-alpine AS build
WORKDIR /app

COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -DskipTests clean package

# Stage 2: Runtime
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

RUN addgroup -S appgroup && adduser -S appuser -G appgroup \
    && mkdir -p /app/workspace /app/agent_workspace_states \
    && chown -R appuser:appgroup /app

COPY --from=build /app/target/*.jar /app/app.jar

USER appuser
EXPOSE 8080

ENV AGENT_ALLOWED_PATHS=/app/workspace \
    AGENT_MEMORY_DIR=/app/agent_workspace_states

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
