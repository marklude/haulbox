FROM gradle:8.12.1-jdk21 AS builder
WORKDIR /workspace
COPY settings.gradle.kts build.gradle.kts gradle.properties ./
COPY libs ./libs
COPY services/parcel-hub-service ./services/parcel-hub-service
COPY services/fleet-service/build.gradle.kts ./services/fleet-service/build.gradle.kts
RUN gradle :services:parcel-hub-service:bootJar --no-daemon

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S haulbox && adduser -S haulbox -G haulbox
COPY --from=builder /workspace/services/parcel-hub-service/build/libs/*.jar app.jar
USER haulbox
EXPOSE 8082
ENTRYPOINT ["java", "-XX:+UseZGC", "-XX:+ZGenerational", "-jar", "/app/app.jar"]
