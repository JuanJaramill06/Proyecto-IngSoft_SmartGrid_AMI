# syntax=docker/dockerfile:1
# =============================================================================
# Imagen del monolito base (docs/specs/04 y 10).
# Se construye desde la RAIZ del repositorio (necesita el pom padre y nucleo):
#   docker build -f src/monolito-base/Dockerfile -t smartgrid/monolito-base .
# El docker-compose de despliegue/monolito ya lo hace asi.
# =============================================================================

# --- Etapa 1: compilar con Maven dentro de Docker (no depende del Maven del host) ---
FROM maven:3.9.6-eclipse-temurin-17-alpine AS compilacion
WORKDIR /fuente

# Los pom de los CINCO modulos del reactor: Maven los lee todos aunque solo compile uno
# (sin esto falla con "Child module ... does not exist").
COPY pom.xml ./
COPY src/nucleo/pom.xml src/nucleo/
COPY src/monolito-base/pom.xml src/monolito-base/
COPY src/simulador-ami/pom.xml src/simulador-ami/
COPY src/arquitectura-distribuida/pom.xml src/arquitectura-distribuida/
COPY src/servidor-aplicacion/pom.xml src/servidor-aplicacion/
COPY src/nucleo/src src/nucleo/src
COPY src/monolito-base/src src/monolito-base/src

# Las pruebas ya corren en el build normal (mvn verify); aqui solo se empaqueta.
# La cache de ~/.m2 evita volver a descargar dependencias en cada build.
RUN --mount=type=cache,target=/root/.m2 \
    mvn -q -B -pl src/monolito-base -am package -DskipTests

# --- Etapa 2: solo el JRE y el jar ---
FROM eclipse-temurin:17-jre-alpine

# Sin root dentro del contenedor.
RUN addgroup -S smartgrid && adduser -S -G smartgrid smartgrid
USER smartgrid
WORKDIR /app

COPY --from=compilacion /fuente/src/monolito-base/target/monolito-base.jar app.jar

# - UTC: el driver JDBC impone la zona de la JVM a cada sesion (RNF-05, db/postgresql.conf).
# - MaxRAMPercentage: la JVM respeta el limite de memoria del contenedor (spec 10).
ENV JAVA_TOOL_OPTIONS="-Duser.timezone=UTC -XX:MaxRAMPercentage=75" \
    PUERTO=8080

EXPOSE 8080

# RNF-03 / RF-39: listo solo si la base responde y la red esta cargada (/salud = 200).
HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=3 \
    CMD wget -q -O /dev/null "http://127.0.0.1:${PUERTO}/salud" || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
