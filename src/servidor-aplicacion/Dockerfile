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
COPY src/servidor-aplicacion/src src/servidor-aplicacion/src

RUN --mount=type=cache,target=/root/.m2 \
    mvn -q -B -pl src/servidor-aplicacion -am package -DskipTests

FROM eclipse-temurin:17-jre-alpine

RUN apk add --no-cache postgresql16-client

RUN addgroup -S smartgrid && adduser -S -G smartgrid smartgrid
USER smartgrid
WORKDIR /app

COPY --from=compilacion /fuente/src/servidor-aplicacion/target/servidor-aplicacion.jar app.jar

ENV JAVA_TOOL_OPTIONS="-Duser.timezone=UTC -XX:MaxRAMPercentage=75" \
    PUERTO=8080

EXPOSE 8080

HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=3 \
    CMD wget -q -O /dev/null "http://127.0.0.1:${PUERTO}/salud" || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
