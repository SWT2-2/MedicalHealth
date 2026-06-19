FROM eclipse-temurin:17-jre

ARG SERVICE_MODULE
ENV JAVA_OPTS=""
WORKDIR /app

COPY backend-services/${SERVICE_MODULE}/target/*.jar /app/app.jar

EXPOSE 8080 8101 8102 8103 8104 8105 8106 8107 8108 8109 8110 8111 8112 8113 8114
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
