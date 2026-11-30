#!/usr/bin/env bash
source "$(dirname "$0")/../comun.sh"

DESPLIEGUE="$RAIZ/despliegue/distribuido"
exigir_env "$DESPLIEGUE"
JAR="$RAIZ/src/simulador-ami/target/simulador-ami-1.0.0-ejecutable.jar"
[[ -f "$JAR" ]] || fallo "falta $JAR (mvn -q -pl src/simulador-ami -am package -DskipTests)"
RED="$(docker network ls --format '{{.Name}}' | grep -E '^smartgrid_dist_default$' || true)"
[[ -n "$RED" ]] || fallo "el distribuido no esta corriendo (bash scripts/distribuido/arrancar.sh)"

docker run --rm --network "$RED" --env-file "$DESPLIEGUE/.env" \
    -v "$JAR:/sim.jar:ro" -v "$PWD:/trabajo" -w /trabajo -u "$(id -u):$(id -g)" \
    eclipse-temurin:17-jre \
    java -jar /sim.jar --destino "ice:SmartGridIceGrid/Locator:tcp -h icegrid -p 4061" "$@"
