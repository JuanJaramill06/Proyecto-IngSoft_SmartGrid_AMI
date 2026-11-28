#!/usr/bin/env bash
# Carga el listado de red (circuitos, transformadores, medidores) y los eventos de cuadrillas
# desde el dataset montado en /datos (CUC "Cargar listado red", RF-09, RF-34) y reinicia el
# monolito para que tome la topologia nueva en memoria (RF-01b).
# Es idempotente: se puede correr de nuevo sin duplicar nada.
#
#   bash scripts/monolito/cargar-red.sh
source "$(dirname "$0")/../comun.sh"

DESPLIEGUE="$RAIZ/despliegue/monolito"
exigir_env "$DESPLIEGUE"

# psql dentro del contenedor. "< /dev/null": psql no lee la entrada estandar, asi el script
# funciona igual si llega por una tuberia (ssh, nohup, otro script).
psql_en_contenedor() {
    docker compose --project-directory "$DESPLIEGUE" exec -T postgres \
        sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 "$@"' psql "$@" < /dev/null
}

info "cargando listado de red (db/cargas/listado_red.sql)"
psql_en_contenedor -q -f /cargas/listado_red.sql

info "cargando eventos de cuadrillas (db/cargas/eventos_cuadrillas.sql)"
psql_en_contenedor -q -f /cargas/eventos_cuadrillas.sql

info "resumen"
psql_en_contenedor -At -c "SELECT 'circuitos=' || (SELECT count(*) FROM circuito)
    || ' transformadores=' || (SELECT count(*) FROM transformador)
    || ' medidores=' || (SELECT count(*) FROM medidor)
    || ' macros=' || (SELECT count(*) FROM medidor WHERE es_macro)
    || ' eventos_cuadrilla=' || (SELECT count(*) FROM evento WHERE origen = 'CUADRILLA')"
psql_en_contenedor -At -c "SELECT archivo || ': ' || filas_ok || ' ok, ' || filas_descartadas || ' descartadas'
    FROM carga_historica ORDER BY id DESC LIMIT 2"

info "reiniciando el monolito para que cargue la topologia en memoria"
docker compose --project-directory "$DESPLIEGUE" restart monolito
esperar_sano "$DESPLIEGUE" 120 monolito
