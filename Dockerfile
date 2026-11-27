# syntax=docker/dockerfile:1
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY . .
ARG APP=investigator
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q -pl "$APP" -am package -DskipTests \
    && cp "$APP"/target/"$APP"-*.jar /app.jar

FROM eclipse-temurin:21-jre AS service
WORKDIR /app
COPY --from=build /app.jar /app/application.jar
USER 10001:10001
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=65", "-jar", "/app/application.jar"]

FROM service AS instrumented
ADD --chown=10001:10001 https://repo.maven.apache.org/maven2/io/opentelemetry/javaagent/opentelemetry-javaagent/2.34.0/opentelemetry-javaagent-2.34.0.jar /app/otel-agent.jar
ENV JAVA_TOOL_OPTIONS="-javaagent:/app/otel-agent.jar"

FROM service
