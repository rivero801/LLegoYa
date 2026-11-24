# Stage 1: Build
FROM eclipse-temurin:25-jdk AS builder
WORKDIR /build

# Maven wrapper and POM files for dependency caching
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY llegoya-commons/pom.xml llegoya-commons/
COPY pedidos-service/pom.xml pedidos-service/
COPY entregas-service/pom.xml entregas-service/
COPY api-gateway/pom.xml api-gateway/

RUN ./mvnw dependency:go-offline -B -pl llegoya-commons,pedidos-service -am || true

# Source files
COPY llegoya-commons/src llegoya-commons/src
COPY pedidos-service/src pedidos-service/src

# Compile and package
RUN ./mvnw clean package -DskipTests -B -pl llegoya-commons,pedidos-service -am

# Stage 2: Runtime
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd -r llegoya && useradd -r -g llegoya -u 1001 -m llegoya

COPY --from=builder --chown=llegoya:llegoya /build/pedidos-service/target/pedidos-service-*.jar app.jar

USER llegoya:llegoya
EXPOSE 8081

ENTRYPOINT ["java", "-jar", "app.jar"]
