FROM maven:3.9.11-eclipse-temurin-17 AS build

ARG SERVICE_DIR
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    mvn --settings .mvn/docker-settings.xml -pl ${SERVICE_DIR} -am -DskipTests \
    -Dmaven.wagon.http.retryHandler.count=5 \
    package

FROM eclipse-temurin:17-jre

ARG SERVICE_DIR
WORKDIR /app
COPY --from=build /workspace/${SERVICE_DIR}/target/*.jar /app/app.jar

ENV JAVA_OPTS=""
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
