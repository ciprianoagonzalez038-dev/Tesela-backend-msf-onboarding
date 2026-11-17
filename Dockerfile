# =============================================================================
# ms-onboarding — imagen Docker (Java 17 / Spring Boot 3.5)
#
# IMPORTANTE: el contexto de build debe ser el directorio padre MS/, no
# ms-onboarding/, porque ms-onboarding depende de ms-commons como artefacto
# Maven local (no existe un pom.xml agregador en el workspace — ver
# CLAUDE.md §1: "Instalar ms-commons primero antes de trabajar en ms-products").
# Construir:
#
#   cd MS/
#   docker build -f ms-onboarding/Dockerfile -t ms-onboarding:latest .
#
# docker-compose.yml (en esta misma carpeta) ya resuelve esto con
# "context: .." — basta con `docker compose up --build` desde ms-onboarding/.
# =============================================================================

# ── Etapa 1: build ───────────────────────────────────────────────────────────
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace

# ms-commons se instala primero en el repo local de Maven del contenedor,
# igual que en el flujo de desarrollo local (mvn install -DskipTests).
COPY ms-commons/pom.xml ms-commons/pom.xml
RUN mvn -q -f ms-commons/pom.xml -DskipTests dependency:go-offline || true
COPY ms-commons/src ms-commons/src
RUN mvn -q -f ms-commons/pom.xml install -DskipTests

# ms-onboarding — ya puede resolver ms-commons desde el repo local recien instalado.
COPY ms-onboarding/pom.xml ms-onboarding/pom.xml
RUN mvn -q -f ms-onboarding/pom.xml -DskipTests dependency:go-offline || true
COPY ms-onboarding/src ms-onboarding/src
RUN mvn -q -f ms-onboarding/pom.xml package -DskipTests

# ── Etapa 2: runtime ─────────────────────────────────────────────────────────
FROM eclipse-temurin:17-jre-jammy
WORKDIR /app

COPY --from=build /workspace/ms-onboarding/target/ms-onboarding-0.0.1-SNAPSHOT.jar app.jar

# Perfil "docker" (ver application-docker.properties): Eureka HA de 3 peers y
# datasource apuntando a host.docker.internal por defecto.
ENV SPRING_PROFILES_ACTIVE=docker

EXPOSE 8005

ENTRYPOINT ["java", "-jar", "app.jar"]
