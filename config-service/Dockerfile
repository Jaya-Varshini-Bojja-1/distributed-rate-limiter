FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY mvnw mvnw
COPY .mvn .mvn
COPY pom.xml pom.xml
COPY snapshot-api snapshot-api
COPY rate-limiter-core rate-limiter-core
COPY config-service config-service
COPY gateway gateway
COPY demo-service demo-service
RUN chmod +x mvnw && ./mvnw -pl config-service -am -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/config-service/target/config-service-*.jar /app/app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
