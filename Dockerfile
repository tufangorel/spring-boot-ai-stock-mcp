# syntax=docker/dockerfile:1

FROM eclipse-temurin:25-jdk AS build
ARG MODULE
WORKDIR /src
COPY mvnw mvnw
COPY .mvn .mvn
COPY pom.xml pom.xml
COPY spring-boot-ai-stock-agent spring-boot-ai-stock-agent
COPY spring-boot-ai-stock-mcp-server spring-boot-ai-stock-mcp-server
COPY spring-boot-ai-stock-mcp-server-load-test spring-boot-ai-stock-mcp-server-load-test
RUN --mount=type=cache,target=/root/.m2 chmod +x mvnw && ./mvnw -B -pl ${MODULE} -am package -DskipTests

FROM eclipse-temurin:25-jre
ARG MODULE
RUN useradd --system --create-home --home-dir /home/app app
WORKDIR /app
COPY --from=build --chown=app:app /src/${MODULE}/target/${MODULE}-0.0.1-SNAPSHOT.jar /app/app.jar
USER app
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
