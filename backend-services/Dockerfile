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
RUN groupadd --system appuser \
    && useradd --system --gid appuser --no-create-home appuser
COPY --chown=appuser:appuser --from=build /workspace/${SERVICE_DIR}/target/*.jar /app/app.jar

USER appuser
ENV JAVA_OPTS=""
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
