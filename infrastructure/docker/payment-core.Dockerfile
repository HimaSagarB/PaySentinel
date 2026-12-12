FROM maven:3.10.2-eclipse-temurin-21-alpine AS build
WORKDIR /workspace
COPY backend/ .
RUN mvn -B -ntp -DskipTests package

FROM eclipse-temurin:21.0.13.1_2-jre-alpine-3.24
RUN apk upgrade --no-cache && addgroup -S paysentinel && adduser -S paysentinel -G paysentinel
WORKDIR /app
COPY --from=build /workspace/payment-core/target/payment-core-0.1.0-SNAPSHOT.jar app.jar
USER paysentinel
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
