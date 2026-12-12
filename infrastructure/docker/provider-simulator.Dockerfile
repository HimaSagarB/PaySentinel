FROM maven:3.10.2-eclipse-temurin-21-alpine AS build
WORKDIR /workspace
COPY backend/ .
RUN mvn -B -ntp -pl provider-simulator -am -DskipTests package
FROM eclipse-temurin:21.0.13.1_2-jre-alpine-3.24
RUN apk upgrade --no-cache && addgroup -S paysentinel && adduser -S paysentinel -G paysentinel
WORKDIR /app
COPY --from=build /workspace/provider-simulator/target/provider-simulator-0.1.0-SNAPSHOT-exec.jar app.jar
USER paysentinel
EXPOSE 8081
ENTRYPOINT ["java","-jar","app.jar"]
