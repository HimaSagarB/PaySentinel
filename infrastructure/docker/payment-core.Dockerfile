FROM eclipse-temurin:21.0.9_10-jdk-alpine AS build
WORKDIR /workspace
COPY backend/ .
RUN ./mvnw -B -ntp -DskipTests package

FROM eclipse-temurin:21.0.9_10-jre-alpine
RUN addgroup -S paysentinel && adduser -S paysentinel -G paysentinel
WORKDIR /app
COPY --from=build /workspace/payment-core/target/payment-core-0.1.0-SNAPSHOT.jar app.jar
USER paysentinel
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
