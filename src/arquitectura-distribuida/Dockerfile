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

# Los pom de los CINCO modulos del reactor: Maven los lee todos aunque solo compile uno
# (sin esto falla con "Child module ... does not exist").
COPY pom.xml ./
COPY src/nucleo/pom.xml src/nucleo/
COPY src/monolito-base/pom.xml src/monolito-base/
COPY src/simulador-ami/pom.xml src/simulador-ami/
COPY src/arquitectura-distribuida/pom.xml src/arquitectura-distribuida/
COPY src/servidor-aplicacion/pom.xml src/servidor-aplicacion/
COPY src/nucleo/src src/nucleo/src
COPY src/arquitectura-distribuida/src src/arquitectura-distribuida/src

#   (nucleo no se "instala" en ~/.m2: dentro de un UNICO reactor con -am, package y
#   dependency:copy-dependencies si lo resuelven; en comandos "mvn" separados, no).
RUN --mount=type=cache,target=/root/.m2 \
    mvn -q -B -pl src/arquitectura-distribuida -am package dependency:copy-dependencies \
        -DskipTests -DincludeScope=runtime -DoutputDirectory=/fuente/src/arquitectura-distribuida/target/lib

# --- Etapa 2: JRE + ZeroC Ice (icegridnode/icegridadmin/icebox) sobre Ubuntu ---
FROM ubuntu:22.04

# Sin esto, tzdata (dependencia indirecta) se queda preguntando la zona horaria y el build
# nunca termina. La zona real de la JVM la fija -Duser.timezone=UTC (RNF-05).
ENV DEBIAN_FRONTEND=noninteractive TZ=UTC

# Solo lo que usa el contenedor: icegridnode (zeroc-icegrid), icebox (zeroc-icebox),
# icegridadmin (zeroc-ice-utils) y el servicio IceStorm (libzeroc-icestorm3.7).
# zeroc-ice-all-runtime arrastraba ~130 paquetes (GUI, PHP, Python, codecs) y tardaba >30 min.
RUN apt-get update && apt-get install -y --no-install-recommends \
        openjdk-17-jre-headless gnupg wget ca-certificates lsb-release && \
    wget -qO- https://download.zeroc.com/GPG-KEY-zeroc-release-B6391CB2CFBA643D | gpg --dearmor -o /usr/share/keyrings/zeroc.gpg && \
    echo "deb [signed-by=/usr/share/keyrings/zeroc.gpg] https://download.zeroc.com/ice/3.7/ubuntu22.04 stable main" \
        > /etc/apt/sources.list.d/zeroc-ice.list && \
    apt-get update && apt-get install -y --no-install-recommends \
        zeroc-icegrid zeroc-icebox zeroc-ice-utils libzeroc-icestorm3.7 && \
    apt-get purge -y gnupg wget && apt-get autoremove -y && \
    rm -rf /var/lib/apt/lists/*

RUN useradd -r -m -d /app smartgrid
WORKDIR /app

COPY --from=compilacion /fuente/src/arquitectura-distribuida/target/arquitectura-distribuida-*.jar /app/app.jar
COPY --from=compilacion /fuente/src/arquitectura-distribuida/target/lib /app/lib
COPY src/arquitectura-distribuida/docker/entrypoint.sh /app/entrypoint.sh

# /app/datos-icegrid existe en la imagen con dueño smartgrid: al montar el volumen
# icegrid_data (vacio) Docker copia ese dueño. Sin esto el volumen queda de root y el
# entrypoint (sin root) no puede crear registro/nodo/storm/salidas.
RUN mkdir -p /app/datos-icegrid && chmod +x /app/entrypoint.sh && chown -R smartgrid:smartgrid /app
USER smartgrid

ENV JAVA_TOOL_OPTIONS="-Duser.timezone=UTC"

# Puerto cliente de IceGrid Registry (spec 10: 14061 en el host); el admin (14062) solo lo usa
# este mismo contenedor (icegridadmin), no hace falta exponerlo a otros servicios.
EXPOSE 4061 4062

HEALTHCHECK --interval=10s --timeout=5s --start-period=40s --retries=6 \
    CMD icegridadmin --Ice.Config=/app/datos-icegrid/nodo.cfg -e "registry list" > /dev/null 2>&1 || exit 1

ENTRYPOINT ["/app/entrypoint.sh"]
