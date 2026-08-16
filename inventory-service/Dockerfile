# Build context is the repo root so the reactor can see orderflow-common.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# All modules are copied because the parent pom declares the full reactor;
# -pl below is what actually limits the build to this service.
COPY pom.xml .
COPY orderflow-common orderflow-common
COPY inventory-service inventory-service
COPY order-service/pom.xml order-service/pom.xml

RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -pl orderflow-common,inventory-service -am package -DskipTests

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S -G app app
WORKDIR /app

COPY --from=build /build/inventory-service/target/inventory-service-*.jar app.jar
RUN chown app:app app.jar

USER app
EXPOSE 8082

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
