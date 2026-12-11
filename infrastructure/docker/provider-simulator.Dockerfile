FROM eclipse-temurin:21.0.9_10-jdk-alpine AS build
WORKDIR /workspace
COPY backend/ .
RUN ./mvnw -B -ntp -pl provider-simulator -am -DskipTests package
FROM eclipse-temurin:21.0.9_10-jre-alpine
RUN addgroup -S paysentinel && adduser -S paysentinel -G paysentinel
WORKDIR /app
COPY --from=build /workspace/provider-simulator/target/provider-simulator-0.1.0-SNAPSHOT-exec.jar app.jar
USER paysentinel
EXPOSE 8081
ENTRYPOINT ["java","-jar","app.jar"]
