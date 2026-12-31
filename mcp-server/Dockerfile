FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -ntp test-compile
FROM build AS package
COPY src src
RUN mvn -B -ntp package -DskipTests

FROM package AS test
CMD ["mvn", "-B", "-ntp", "test"]

FROM eclipse-temurin:21-jre
COPY --from=package /app/target/mcp.jar /mcp.jar
USER 10001
ENTRYPOINT ["java", "-jar", "/mcp.jar"]
