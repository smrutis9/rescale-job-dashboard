FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -ntp test-compile
COPY src src
RUN mvn -B -ntp package -DskipTests

FROM build AS test
CMD ["mvn", "-B", "-ntp", "test"]

FROM eclipse-temurin:21-jre
COPY --from=build /app/target/jobs.jar /jobs.jar
USER 10001
ENTRYPOINT ["java", "-jar", "/jobs.jar"]
