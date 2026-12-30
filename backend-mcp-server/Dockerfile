FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY backend-mcp-server/pom.xml ./backend-mcp-server/pom.xml
COPY backend-mcp-server/src ./backend-mcp-server/src
RUN mvn -f backend-mcp-server/pom.xml -DskipTests clean package

FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
RUN useradd -m -u 10001 traveldesk
USER traveldesk
WORKDIR /app
COPY --from=build /workspace/backend-mcp-server/target/backend-mcp-server-*.jar /app/app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
