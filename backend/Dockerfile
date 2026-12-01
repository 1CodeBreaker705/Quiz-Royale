# ==========================================
# Stage 1: Build executable JAR with Gradle
# ==========================================
FROM eclipse-temurin:25-jdk AS builder
WORKDIR /app

COPY gradlew .
COPY gradle gradle
COPY build.gradle settings.gradle ./
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon

COPY src src
RUN ./gradlew bootJar -x test --no-daemon

# ==========================================
# Stage 2: Minimal Java 25 Runtime Image
# ==========================================
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN groupadd --system appuser && useradd --system --gid appuser appuser

COPY --from=builder /app/build/libs/*-SNAPSHOT.jar app.jar
RUN chown appuser:appuser app.jar

USER appuser
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
