# syntax=docker/dockerfile:1.7
FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /workspace

COPY pom.xml ./
COPY libs/pulseops-common/pom.xml ./libs/pulseops-common/pom.xml
COPY services/eureka-server/pom.xml ./services/eureka-server/pom.xml
COPY services/api-gateway/pom.xml ./services/api-gateway/pom.xml
COPY services/alert-ingestion-service/pom.xml ./services/alert-ingestion-service/pom.xml
COPY services/rule-engine-service/pom.xml ./services/rule-engine-service/pom.xml
COPY services/incident-lifecycle-service/pom.xml ./services/incident-lifecycle-service/pom.xml
COPY services/escalation-service/pom.xml ./services/escalation-service/pom.xml
COPY services/notification-dispatch-service/pom.xml ./services/notification-dispatch-service/pom.xml
COPY services/audit-service/pom.xml ./services/audit-service/pom.xml
COPY libs/pulseops-common/src ./libs/pulseops-common/src
COPY services/notification-dispatch-service/src ./services/notification-dispatch-service/src

RUN --mount=type=cache,target=/root/.m2 mvn -pl services/notification-dispatch-service -am package -DskipTests -B

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -g 10001 -S pulseops && adduser -u 10001 -S pulseops -G pulseops
COPY --from=build /workspace/services/notification-dispatch-service/target/notification-dispatch-service-*.jar app.jar
RUN chown 10001:10001 app.jar
USER 10001:10001
EXPOSE 8085
ENTRYPOINT ["sh", "-c", "exec java ${JAVA_OPTS:--XX:MaxRAMPercentage=75.0 -XX:InitialRAMPercentage=25.0} -jar /app/app.jar"]
