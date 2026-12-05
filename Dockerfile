# syntax=docker/dockerfile:1.7

# ---- build stage ------------------------------------------------------------
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
# Dependencies first, so a code change doesn't re-download them.
COPY pom.xml .
RUN mvn -q -B -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package \
 && mv target/*.jar target/app.jar

# ---- runtime stage ----------------------------------------------------------
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Render free instances have 512 MB. Serial GC and C1-only JIT keep the
# footprint and startup time down. The port comes from Render's PORT
# (server.port=${PORT:8081} in application.yml).
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC -XX:TieredStopAtLevel=1"

RUN addgroup -S app && adduser -S app -G app \
 && chown -R app:app /app

COPY --from=build --chown=app:app /app/target/app.jar /app/app.jar

USER app
EXPOSE 8081

# exec: the JVM is PID 1, gets SIGTERM on redeploy and shuts down cleanly
# (in-flight messages are nacked and redelivered, not lost).
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
