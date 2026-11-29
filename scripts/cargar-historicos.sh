#!/usr/bin/env bash
# Carga la telemetria del año piloto (telemetria_ami_piloto.csv, ~47 GB) en la tabla lectura
# con COPY (db/cargas/telemetria_anual.sql), en el despliegue indicado. Es la ruta para el
# dataset real (RF-09b, D-28): la API de carga por JDBC sirve para archivos chicos o de un mes.
#
#   bash scripts/cargar-historicos.sh monolito            # año completo (horas en el HDD)
#   bash scripts/cargar-historicos.sh distribuido 3       # solo marzo de 2025
#
# Idempotente: vuelve a cargar el periodo sin duplicar. Antes de correrla en el laboratorio,
# confirmar que no haya otros equipos midiendo (la carga satura el disco).
source "$(dirname "$0")/comun.sh"

destino="${1:-}"
mes="${2:-0}"
[[ "$destino" == monolito || "$destino" == distribuido ]] \
    || fallo "uso: bash scripts/cargar-historicos.sh monolito|distribuido [mes 1-12]"
[[ "$mes" =~ ^([0-9]|1[0-2])$ ]] || fallo "el mes debe ser 1..12 (0 o vacio = año completo)"

DESPLIEGUE="$RAIZ/despliegue/$destino"
exigir_env "$DESPLIEGUE"
ARCHIVO=/datos/telemetria_ami_piloto.csv

if (( mes == 0 )); then
    programa="cat $ARCHIVO"
    truncar="$(printf 'lectura_2025_%02d, ' {1..12})"
    truncar="${truncar%, }"
else
    mm="$(printf '%02d' "$mes")"
    # Primera linea (encabezado) + filas cuyo timestamp empieza por 2025-MM.
    programa="awk -F, 'NR == 1 || substr(\$3, 1, 7) == \"2025-$mm\"' $ARCHIVO"
    truncar="lectura_2025_$mm"
fi

psql_en_contenedor() {
    docker compose --project-directory "$DESPLIEGUE" exec -T postgres \
        sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 "$@"' psql "$@" < /dev/null
}

info "cargando $ARCHIVO ($([[ $mes == 0 ]] && echo 'año completo' || echo "mes $mes")) en $destino"
inicio=$SECONDS
psql_en_contenedor -q -v mes="$mes" -v programa="$programa" -v truncar="$truncar" \
    -f /cargas/telemetria_anual.sql
ok "carga terminada en $(( (SECONDS - inicio) / 60 )) min"
psql_en_contenedor -At -c "SELECT 'carga ' || id || ': ' || estado || ', ' || filas_ok || ' filas, '
    || to_char(fin - inicio, 'HH24:MI:SS') FROM carga_historica ORDER BY id DESC LIMIT 1"
