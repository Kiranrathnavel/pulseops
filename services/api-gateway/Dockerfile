FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /workspace

COPY pom.xml ./
COPY libs/pulseops-common/pom.xml ./libs/pulseops-common/pom.xml
COPY services/eureka-server/pom.xml ./services/eureka-server/pom.xml
COPY services/api-gateway/pom.xml ./services/api-gateway/pom.xml
COPY services/alert-ingestion-service/pom.xml ./services/alert-ingestion-service/pom.xml
COPY services/incident-lifecycle-service/pom.xml ./services/incident-lifecycle-service/pom.xml
RUN mvn -pl services/api-gateway -am dependency:resolve dependency:resolve-plugins -B

COPY libs/pulseops-common/src ./libs/pulseops-common/src
COPY services/api-gateway/src ./services/api-gateway/src
RUN mvn -pl services/api-gateway -am package -DskipTests -B

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S pulseops && adduser -S pulseops -G pulseops
COPY --from=build /workspace/services/api-gateway/target/api-gateway-*.jar app.jar
RUN chown pulseops:pulseops app.jar
USER pulseops
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
