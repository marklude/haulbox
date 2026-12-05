FROM gradle:8.12.1-jdk21 AS builder
WORKDIR /workspace
COPY settings.gradle.kts build.gradle.kts gradle.properties ./
COPY libs ./libs
COPY services/fleet-service ./services/fleet-service
COPY services/parcel-hub-service/build.gradle.kts ./services/parcel-hub-service/build.gradle.kts
RUN gradle :services:fleet-service:bootJar --no-daemon

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S haulbox && adduser -S haulbox -G haulbox
COPY --from=builder /workspace/services/fleet-service/build/libs/*.jar app.jar
USER haulbox
EXPOSE 8081 9091
ENTRYPOINT ["java", "-XX:+UseZGC", "-XX:+ZGenerational", "-jar", "/app/app.jar"]
