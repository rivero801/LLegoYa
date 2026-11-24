# Stage 1: Build
FROM eclipse-temurin:25-jdk@sha256:ce2ef9d2d67a68de5e196d4de9d743327c44a10b57fe02ec39f572c652cacfd3 AS builder
WORKDIR /build

# Maven wrapper and POM files for dependency caching
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw
COPY llegoya-commons/pom.xml llegoya-commons/
COPY entregas-service/pom.xml entregas-service/
COPY pedidos-service/pom.xml pedidos-service/
COPY api-gateway/pom.xml api-gateway/

RUN ./mvnw dependency:go-offline -B -pl llegoya-commons,entregas-service -am || true

# Source files
COPY llegoya-commons/src llegoya-commons/src
COPY entregas-service/src entregas-service/src

# Compile and package
RUN ./mvnw clean package -DskipTests -B -pl llegoya-commons,entregas-service -am

# Stage 2: Runtime
FROM eclipse-temurin:25-jre@sha256:4ed132f6832e9804b123e89a849a7b4502756ae64a4ee08ebab939d9d5d0a9fa
WORKDIR /app

RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd -r llegoya && useradd -r -g llegoya -u 1001 -m llegoya

COPY --from=builder --chown=llegoya:llegoya /build/entregas-service/target/entregas-service-*.jar app.jar

USER llegoya:llegoya
EXPOSE 8082

ENTRYPOINT ["java", "-jar", "app.jar"]
