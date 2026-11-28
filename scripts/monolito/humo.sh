#!/usr/bin/env bash
# Prueba de humo del monolito DESPLEGADO (AC-04-1, RF-10, RF-11, RF-12): recorre en segundos
# todo el camino con datagramas reales y dice si pasa o falla. Sirve antes de cada corrida de
# metricas (09) y como demostracion en vivo (RF-48).
#
#   bash scripts/monolito/humo.sh
#   SMARTGRID_MONOLITO_URL=http://127.0.0.1:18081 bash scripts/monolito/humo.sh
#
# Requiere el monolito arriba y el listado de red cargado (cargar-red.sh). Usa medidores y
# la hora actual, asi que se puede repetir sin chocar con corridas anteriores.
source "$(dirname "$0")/../comun.sh"

DESPLIEGUE="$RAIZ/despliegue/monolito"
puerto="$(grep -E '^SMARTGRID_MONOLITO_PUERTO_HOST=' "$DESPLIEGUE/.env" 2>/dev/null | cut -d= -f2 || true)"
# SMARTGRID_MONOLITO_URL permite apuntar a otra instancia (p. ej. por un tunel SSH).
M="${SMARTGRID_MONOLITO_URL:-http://127.0.0.1:${puerto:-18081}}"

pasan=0
fallan=0
revisar() {   # revisar <descripcion> <condicion verdadera?>
    if [[ "$2" == "si" ]]; then
        ok "$1"; pasan=$((pasan + 1))
    else
        printf '\033[1;31mFALLA\033[0m %s\n' "$1"; fallan=$((fallan + 1))
    fi
}
si() { "$@" > /dev/null 2>&1 && echo si || echo no; }

# campo <json> <nombre>: valor de un campo simple del JSON (sin depender de jq).
campo() { sed -n "s/.*\"$2\":\"\{0,1\}\([^\",}]*\).*/\1/p" <<< "$1" | head -1; }

# enviar <ruta> <json> -> "<cuerpo> <codigo HTTP>" (000 si no hubo respuesta: no aborta el script)
enviar() { curl -s -X "${3:-POST}" "$M$1" -H 'Content-Type: application/json' -d "$2" -w ' %{http_code}' || true; }
codigo() { awk '{print $NF}' <<< "$1"; }

datagrama() {   # datagrama <medidor> <evento> <voltaje>
    printf '{"meter_id":"%s","transformer_id":"T-101","timestamp":"%s","voltage_rms":%s,"active_power":0.8,"cumulative_kwh":4411.13,"event_code":"%s"}' \
        "$1" "$AHORA" "$3" "$2"
}

AHORA="$(date -u +%Y-%m-%dT%H:%M:%S).$(printf '%03d' $((RANDOM % 1000)))Z"
info "monolito en $M, instante de prueba $AHORA"

# 1. Salud (RNF-03).
salud="$(curl -s "$M/salud" || true)"
revisar "/salud responde UP" "$( [[ "$(campo "$salud" estado)" == "UP" ]] && echo si || echo no)"
transformadores="$(campo "$salud" transformadores)"
revisar "la red esta cargada (${transformadores:-0} transformadores)" "$( (( ${transformadores:-0} > 0 )) && echo si || echo no)"

# 2. Suscripcion SSE de un operador de MT-01 (Observer, RF-11), en segundo plano.
sse="$(mktemp)"
curl -sN --max-time 20 "$M/api/alarmas/stream?circuitos=MT-01" > "$sse" &
pid_sse=$!
trap 'kill $pid_sse 2>/dev/null || true; rm -f "$sse"' EXIT
sleep 1

# 3. Ingesta sincrona (RF-10) e idempotencia (RF-02).
r="$(enviar /api/datagramas "$(datagrama SM-0003 NORMAL 119.6)")"
revisar "lectura NORMAL -> 202 nuevo" "$( [[ "$(codigo "$r")" == 202 && "$(campo "$r" nuevo)" == true ]] && echo si || echo no)"
r="$(enviar /api/datagramas "$(datagrama SM-0003 NORMAL 119.6)")"
revisar "la misma lectura otra vez -> 202 sin duplicar" "$( [[ "$(codigo "$r")" == 202 && "$(campo "$r" nuevo)" == false ]] && echo si || echo no)"

# 4. Rechazo con motivos (RF-01).
r="$(enviar /api/datagramas "$(datagrama SM-0003 INVENTADO 500)")"
revisar "datagrama invalido -> 400 con motivos" "$( [[ "$(codigo "$r")" == 400 ]] && grep -q motivos <<< "$r" && echo si || echo no)"

# 5. Critico -> alarma -> aviso por SSE (AC-04-1).
inicio_ms=$(date +%s%3N)
r="$(enviar /api/datagramas "$(datagrama SM-0004 LAST_GASP 0)")"
alarma="$(campo "$r" alarma_id)"
revisar "LAST_GASP -> 202 con alarma ${alarma:-?}" "$( [[ "$(codigo "$r")" == 202 && -n "$alarma" && "$alarma" != null ]] && echo si || echo no)"
llego=no
for _ in $(seq 1 50); do
    if grep -q "\"id\":$alarma," "$sse" 2>/dev/null; then llego=si; break; fi
    sleep 0.1
done
revisar "el operador de MT-01 recibe la alarma por SSE ($(( $(date +%s%3N) - inicio_ms )) ms)" "$llego"

# 6. Atender (una vez gana, la segunda es 409).
r="$(enviar "/api/alarmas/$alarma" '{"atendida_por":"humo"}' PATCH)"
revisar "atender la alarma -> 200 ATENDIDA" "$( [[ "$(codigo "$r")" == 200 && "$(campo "$r" estado)" == ATENDIDA ]] && echo si || echo no)"
r="$(enviar "/api/alarmas/$alarma" '{"atendida_por":"otro"}' PATCH)"
revisar "atenderla otra vez -> 409" "$( [[ "$(codigo "$r")" == 409 ]] && echo si || echo no)"

# 7. Balance en modo demo (RF-12, RF-24b): un mes y un transformador.
r="$(enviar /api/balance/ejecutar '{"meses":[1],"transformadores":["T-101"]}')"
if [[ "$(codigo "$r")" == 202 ]]; then
    estado=EN_CURSO
    for _ in $(seq 1 60); do
        estado="$(campo "$(curl -s "$M/api/balance/ejecucion" || true)" estado)"
        [[ "$estado" != EN_CURSO ]] && break
        sleep 1
    done
    revisar "balance demo termina ($estado)" "$( [[ "$estado" == COMPLETADA ]] && echo si || echo no)"
else
    revisar "balance demo se lanza (HTTP $(codigo "$r"); 409 = ya habia uno en curso)" no
fi

echo
if (( fallan == 0 )); then
    ok "prueba de humo: $pasan de $pasan pasan"
else
    fallo "prueba de humo: $fallan de $((pasan + fallan)) fallan"
fi
