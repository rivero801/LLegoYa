# Stage 1: Build
FROM eclipse-temurin:25-jdk AS builder
WORKDIR /build

# Maven wrapper and POM files for dependency caching
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY llegoya-commons/pom.xml llegoya-commons/
COPY api-gateway/pom.xml api-gateway/
COPY pedidos-service/pom.xml pedidos-service/
COPY entregas-service/pom.xml entregas-service/

RUN ./mvnw dependency:go-offline -B -pl llegoya-commons,api-gateway -am || true

# Source files
COPY llegoya-commons/src llegoya-commons/src
COPY api-gateway/src api-gateway/src

# Compile and package
RUN ./mvnw clean package -DskipTests -B -pl llegoya-commons,api-gateway -am

# Stage 2: Runtime
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd -r llegoya && useradd -r -g llegoya -u 1001 -m llegoya

COPY --from=builder --chown=llegoya:llegoya /build/api-gateway/target/api-gateway-*.jar app.jar

USER llegoya:llegoya
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
