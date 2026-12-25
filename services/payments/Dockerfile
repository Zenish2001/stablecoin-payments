# Build: docker build -t payments services/payments
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
# Download Gradle and the dependencies first, so code changes reuse this layer.
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN ./gradlew --no-daemon -q dependencies > /dev/null
COPY src src
RUN ./gradlew --no-daemon -q bootJar -x test

FROM eclipse-temurin:25-jre
# Run as an unprivileged user, never root.
RUN useradd --system --uid 10001 payments
USER payments
WORKDIR /app
COPY --from=build /src/build/libs/payments-*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
