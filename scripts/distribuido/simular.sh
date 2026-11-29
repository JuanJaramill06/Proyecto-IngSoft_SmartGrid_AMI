#!/usr/bin/env bash
# Corre el simulador contra el distribuido (D-26: primer salto ICE via IceGrid).
#
# El simulador corre en un contenedor DENTRO de la red de Docker del despliegue: el registro de
# IceGrid devuelve los endpoints de receptor-datagramas como "icegrid:<puerto dinamico>", que
# solo existen en esa red (desde el host, por el puerto 14061 publicado, se llega al registro
# pero no a los receptores y todo sale con codigo 0).
#
#   bash scripts/distribuido/simular.sh --tasa 24 --duracion 60 --medidores 640 --macros 80 \
#       --pct-criticos 0.02 --id-corrida dist-e1
#
# Las metricas quedan en ./metricas/envios-<id-corrida>.csv (carpeta actual). Las claves de
# dispositivo salen del .env del despliegue. Requiere el jar:
#   mvn -q -pl src/simulador-ami -am package -DskipTests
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
