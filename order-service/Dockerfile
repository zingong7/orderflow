# Build context is the repo root so the reactor can see orderflow-common.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# All modules are copied because the parent pom declares the full reactor;
# -pl below is what actually limits the build to this service.
COPY pom.xml .
COPY orderflow-common orderflow-common
COPY order-service order-service
COPY inventory-service/pom.xml inventory-service/pom.xml

# Cache mount keeps ~/.m2 between builds instead of re-downloading the world.
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -pl orderflow-common,order-service -am package -DskipTests

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S -G app app
WORKDIR /app

COPY --from=build /build/order-service/target/order-service-*.jar app.jar
RUN chown app:app app.jar

USER app
EXPOSE 8081

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
