FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /workspace

COPY pom.xml ./
COPY services/incident-core/pom.xml ./services/incident-core/pom.xml
RUN mvn -pl services/incident-core -am dependency:resolve dependency:resolve-plugins -B

COPY services/incident-core/src ./services/incident-core/src
RUN mvn -pl services/incident-core package -DskipTests -B

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S pulseops && adduser -S pulseops -G pulseops
COPY --from=build /workspace/services/incident-core/target/incident-core-*.jar app.jar
RUN chown pulseops:pulseops app.jar

USER pulseops
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
