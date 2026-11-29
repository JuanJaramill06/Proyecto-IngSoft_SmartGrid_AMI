# syntax=docker/dockerfile:1
# =============================================================================
# Imagen del nodo IceGrid del distribuido (docs/specs/07/10, D-20/D-21): UN icegridnode
# (con el registro colocado) que activa, como procesos hijos, receptor-datagramas (x2),
# consumidor-datagramas (x2), IceStorm (topic.lecturas), maestro-analitica y los 3
# worker-balance, exactamente como ya lo define despliegue/distribuido/icegrid/smartgrid.xml
# y como ya lo prueban IceGridMaestroTest/IceGridReceptorTest con un icegridnode real.
#
# Se construye desde la RAIZ del repositorio:
#   docker build -f src/arquitectura-distribuida/Dockerfile -t smartgrid/icegrid-node .
#
# NOTA (ver docs/decisiones.md D-29): los paquetes/repositorio APT de ZeroC Ice para Ubuntu
# de abajo son el mejor esfuerzo sin poder probar el build en este entorno (sin Docker
# funcionando); VERIFICAR contra https://zeroc.com/en/ice/downloads el nombre exacto del
# paquete/repositorio para la version de Ubuntu del PC del laboratorio antes del despliegue
# real, y ajustar si cambio.
# =============================================================================

# --- Etapa 1: compilar con Maven y resolver las dependencias de runtime ---
FROM maven:3.9.6-eclipse-temurin-17-alpine AS compilacion
WORKDIR /fuente

COPY pom.xml ./
COPY src/nucleo/pom.xml src/nucleo/
COPY src/arquitectura-distribuida/pom.xml src/arquitectura-distribuida/
COPY src/nucleo/src src/nucleo/src
COPY src/arquitectura-distribuida/src src/arquitectura-distribuida/src

#   (nucleo no se "instala" en ~/.m2: dentro de un UNICO reactor con -am, package y
#   dependency:copy-dependencies si lo resuelven; en comandos "mvn" separados, no).
RUN --mount=type=cache,target=/root/.m2 \
    mvn -q -B -pl src/arquitectura-distribuida -am package dependency:copy-dependencies \
        -DskipTests -DincludeScope=runtime -DoutputDirectory=/fuente/src/arquitectura-distribuida/target/lib

# --- Etapa 2: JRE + ZeroC Ice (icegridnode/icegridadmin/icebox) sobre Ubuntu ---
FROM ubuntu:22.04

RUN apt-get update && apt-get install -y --no-install-recommends \
        openjdk-17-jre-headless gnupg wget ca-certificates lsb-release && \
    wget -qO- https://zeroc.com/download/GPG-KEY-zeroc-release-6.0 | gpg --dearmor -o /usr/share/keyrings/zeroc.gpg && \
    echo "deb [signed-by=/usr/share/keyrings/zeroc.gpg] https://download.zeroc.com/ice/3.7/ubuntu22.04 stable main" \
        > /etc/apt/sources.list.d/zeroc-ice.list && \
    apt-get update && apt-get install -y --no-install-recommends \
        zeroc-ice-all-runtime zeroc-ice-utils && \
    apt-get purge -y gnupg wget && apt-get autoremove -y && \
    rm -rf /var/lib/apt/lists/*

RUN useradd -r -m -d /app smartgrid
WORKDIR /app

COPY --from=compilacion /fuente/src/arquitectura-distribuida/target/arquitectura-distribuida-*.jar /app/app.jar
COPY --from=compilacion /fuente/src/arquitectura-distribuida/target/lib /app/lib
COPY src/arquitectura-distribuida/docker/entrypoint.sh /app/entrypoint.sh

RUN chmod +x /app/entrypoint.sh && chown -R smartgrid:smartgrid /app
USER smartgrid

ENV JAVA_TOOL_OPTIONS="-Duser.timezone=UTC"

# Puerto cliente de IceGrid Registry (spec 10: 14061 en el host); el admin (14062) solo lo usa
# este mismo contenedor (icegridadmin), no hace falta exponerlo a otros servicios.
EXPOSE 4061 4062

HEALTHCHECK --interval=10s --timeout=5s --start-period=40s --retries=6 \
    CMD icegridadmin --Ice.Config=/app/datos-icegrid/nodo.cfg -e "registry list" > /dev/null 2>&1 || exit 1

ENTRYPOINT ["/app/entrypoint.sh"]
