#!/usr/bin/env bash
# E6 (docs/specs/09): analisis anual -> aqui el balance de UN mes con el dataset real,
# monolito (secuencial) vs distribuido (maestro + workers). Mismo mes y mismos datos en los dos.
#
#   bash scripts/metricas/e6.sh monolito 3
#   bash scripts/metricas/e6.sh distribuido 3
#
# Deja en resultados/<destino>/E6-mes<M>/:
#   ejecucion.json   lo que devuelve GET /api/balance/ejecucion (duracion_ms, memoria pico, ...)
#   resultados.json  GET /api/balance/resultados (balance y perdida por transformador)
#   recursos.csv     cada 2 s: hora, carga del PC, CPU% y RAM de cada contenedor del despliegue
#   carga.txt        carga antes y despues
source "$(dirname "$0")/../comun.sh"

destino="${1:-}"; mes="${2:-3}"
[[ "$destino" == monolito || "$destino" == distribuido ]] || fallo "uso: e6.sh monolito|distribuido [mes]"
DESPLIEGUE="$RAIZ/despliegue/$destino"
if [[ "$destino" == monolito ]]; then URL=http://127.0.0.1:18081; PROYECTO=smartgrid_mono
else URL=http://127.0.0.1:18080; PROYECTO=smartgrid_dist; fi
SALIDA="$RAIZ/resultados/$destino/E6-mes$mes"
mkdir -p "$SALIDA"

# Sesion de ANALISTA (BALANCE_EJECUTAR/BALANCE_CONSULTAR, D-32).
CLAVE="analista-e6-$(date +%s)"
bash "$RAIZ/scripts/crear-usuario.sh" "despliegue/$destino" analista-e6 "$CLAVE" ANALISTA > /dev/null
token="$(curl -s -X POST "$URL/api/auth/login" -H 'Content-Type: application/json' \
    -d "{\"nombre\":\"analista-e6\",\"clave\":\"$CLAVE\"}" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
[[ -n "$token" ]] || fallo "no se pudo iniciar sesion como analista-e6 en $URL"
H=(-H "Authorization: Bearer $token" -H 'Content-Type: application/json')

echo "antes $(date -u +%FT%TZ) carga=$(cut -d' ' -f1-3 /proc/loadavg)" > "$SALIDA/carga.txt"
echo "hora,carga1,contenedor,cpu_pct,ram" > "$SALIDA/recursos.csv"
( while true; do
    h="$(date -u +%T)"; c="$(cut -d' ' -f1 /proc/loadavg)"
    docker stats --no-stream --format '{{.Name}},{{.CPUPerc}},{{.MemUsage}}' $(docker ps -q --filter "name=$PROYECTO") \
        | sed "s|^|$h,$c,|; s|%||; s| / .*||" >> "$SALIDA/recursos.csv"
    sleep 2
  done ) &
MUESTREO=$!
trap 'kill $MUESTREO 2>/dev/null' EXIT

info "lanzando balance del mes $mes en $destino"
inicio=$(date +%s)
r="$(curl -s -w ' %{http_code}' -X POST "$URL/api/balance/ejecutar" "${H[@]}" -d "{\"meses\":[$mes]}")"
[[ "${r##* }" == 202 || "${r##* }" == 200 ]] || fallo "no se lanzo el balance: $r"
while true; do
    e="$(curl -s "$URL/api/balance/ejecucion" "${H[@]}")"
    grep -q '"estado":"EN_CURSO"' <<< "$e" || break
    sleep 2
done
fin=$(date +%s)
kill $MUESTREO 2>/dev/null
echo "despues $(date -u +%FT%TZ) carga=$(cut -d' ' -f1-3 /proc/loadavg)" >> "$SALIDA/carga.txt"
echo "$e" > "$SALIDA/ejecucion.json"
curl -s "$URL/api/balance/resultados" "${H[@]}" > "$SALIDA/resultados.json"
ok "$destino E6 mes $mes: $(( fin - inicio )) s de reloj; $e"
cat "$SALIDA/carga.txt"
