# Built from the repo root, because the code is generated from the shared
# proto/ folder: docker build -f services/payments/Dockerfile .
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src/services/payments
# Download Gradle and the dependencies first, so code changes reuse this layer.
COPY services/payments/gradlew services/payments/settings.gradle.kts services/payments/build.gradle.kts ./
COPY services/payments/gradle gradle
RUN ./gradlew --no-daemon -q dependencies > /dev/null
COPY proto /src/proto
COPY services/payments/src src
RUN ./gradlew --no-daemon -q bootJar -x test

FROM eclipse-temurin:25-jre
# Run as an unprivileged user, never root.
RUN useradd --system --uid 10001 payments
USER payments
WORKDIR /app
COPY --from=build /src/services/payments/build/libs/payments-*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
