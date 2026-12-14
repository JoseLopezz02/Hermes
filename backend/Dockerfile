FROM eclipse-temurin:25-jdk AS build

WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY src src

# The cache mount keeps the downloaded libraries between builds, so only the first build is slow.
# Tests are skipped here: they start containers with Testcontainers, so run them with ./mvnw test.
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -Dmaven.test.skip=true package

# 2. Run it on a smaller image, with no JDK, Maven or source code, and not as root.
FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
USER 1000
ENTRYPOINT ["java", "-jar", "app.jar"]
