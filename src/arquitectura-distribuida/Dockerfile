# syntax=docker/dockerfile:1

FROM maven:3.9.6-eclipse-temurin-17-alpine AS compilacion
WORKDIR /fuente

COPY pom.xml ./
COPY src/nucleo/pom.xml src/nucleo/
COPY src/monolito-base/pom.xml src/monolito-base/
COPY src/simulador-ami/pom.xml src/simulador-ami/
COPY src/arquitectura-distribuida/pom.xml src/arquitectura-distribuida/
COPY src/servidor-aplicacion/pom.xml src/servidor-aplicacion/
COPY src/nucleo/src src/nucleo/src
COPY src/arquitectura-distribuida/src src/arquitectura-distribuida/src

RUN --mount=type=cache,target=/root/.m2 \
    mvn -q -B -pl src/arquitectura-distribuida -am package dependency:copy-dependencies \
        -DskipTests -DincludeScope=runtime -DoutputDirectory=/fuente/src/arquitectura-distribuida/target/lib

FROM ubuntu:22.04

ENV DEBIAN_FRONTEND=noninteractive TZ=UTC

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

RUN mkdir -p /app/datos-icegrid && chmod +x /app/entrypoint.sh && chown -R smartgrid:smartgrid /app
USER smartgrid

ENV JAVA_TOOL_OPTIONS="-Duser.timezone=UTC"

EXPOSE 4061 4062

HEALTHCHECK --interval=10s --timeout=5s --start-period=40s --retries=6 \
    CMD icegridadmin --Ice.Config=/app/datos-icegrid/nodo.cfg -e "registry list" > /dev/null 2>&1 || exit 1

ENTRYPOINT ["/app/entrypoint.sh"]
