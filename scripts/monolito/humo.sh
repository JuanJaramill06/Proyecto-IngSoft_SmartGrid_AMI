#!/usr/bin/env bash
source "$(dirname "$0")/../comun.sh"

DESPLIEGUE="$RAIZ/despliegue/monolito"
puerto="$(grep -E '^SMARTGRID_MONOLITO_PUERTO_HOST=' "$DESPLIEGUE/.env" 2>/dev/null | cut -d= -f2 || true)"
clave_medidores="$(grep -E '^SMARTGRID_CLAVE_MEDIDORES=' "$DESPLIEGUE/.env" 2>/dev/null | cut -d= -f2 || true)"
[[ -n "$clave_medidores" ]] || fallo "falta SMARTGRID_CLAVE_MEDIDORES en $DESPLIEGUE/.env (spec 08: sin ella, todo /api/datagramas da 401)"
M="${SMARTGRID_MONOLITO_URL:-http://127.0.0.1:${puerto:-18081}}"

pasan=0
fallan=0
revisar() {
    if [[ "$2" == "si" ]]; then
        ok "$1"; pasan=$((pasan + 1))
    else
        printf '\033[1;31mFALLA\033[0m %s\n' "$1"; fallan=$((fallan + 1))
    fi
}
si() { "$@" > /dev/null 2>&1 && echo si || echo no; }

campo() { sed -n "s/.*\"$2\":\"\{0,1\}\([^\",}]*\).*/\1/p" <<< "$1" | head -1; }

enviar() {
    local auth=(); [[ -n "${4:-}" ]] && auth=(-H "Authorization: Bearer $4")
    [[ -n "${5:-}" ]] && auth+=(-H "X-Device-Key: $5")
    curl -s -X "${3:-POST}" "$M$1" -H 'Content-Type: application/json' "${auth[@]}" -d "$2" -w ' %{http_code}' || true
}
codigo() { awk '{print $NF}' <<< "$1"; }

enviar_datagrama() {
    enviar /api/datagramas "$1" POST "" "$clave_medidores"
}

token_de() {
    bash "$RAIZ/scripts/crear-usuario.sh" despliegue/monolito "$1" clave-de-humo-12345 "$2" > /dev/null
    campo "$(curl -s -X POST "$M/api/auth/login" -H 'Content-Type: application/json' \
        -d "{\"nombre\":\"$1\",\"clave\":\"clave-de-humo-12345\"}")" token
}

datagrama() {
    printf '{"meter_id":"%s","transformer_id":"T-101","timestamp":"%s","voltage_rms":%s,"active_power":0.8,"cumulative_kwh":4411.13,"event_code":"%s"}' \
        "$1" "$AHORA" "$3" "$2"
}

AHORA="$(date -u +%Y-%m-%dT%H:%M:%S).$(printf '%03d' $((RANDOM % 1000)))Z"
info "monolito en $M, instante de prueba $AHORA"

info "creando usuarios de prueba (operador y analista) para las llamadas protegidas (D-32)"
operador="$(token_de "humo-operador-$$" OPERADOR)"
analista="$(token_de "humo-analista-$$" ANALISTA)"

salud="$(curl -s "$M/salud" || true)"
revisar "/salud responde UP" "$( [[ "$(campo "$salud" estado)" == "UP" ]] && echo si || echo no)"
transformadores="$(campo "$salud" transformadores)"
revisar "la red esta cargada (${transformadores:-0} transformadores)" "$( (( ${transformadores:-0} > 0 )) && echo si || echo no)"

sse="$(mktemp)"
curl -sN --max-time 20 -H "Authorization: Bearer $operador" "$M/api/alarmas/stream?circuitos=MT-01" > "$sse" &
pid_sse=$!
trap 'kill $pid_sse 2>/dev/null || true; rm -f "$sse"' EXIT
sleep 1

r="$(enviar_datagrama "$(datagrama SM-0003 NORMAL 119.6)")"
revisar "lectura NORMAL -> 202 nuevo" "$( [[ "$(codigo "$r")" == 202 && "$(campo "$r" nuevo)" == true ]] && echo si || echo no)"
r="$(enviar_datagrama "$(datagrama SM-0003 NORMAL 119.6)")"
revisar "la misma lectura otra vez -> 202 sin duplicar" "$( [[ "$(codigo "$r")" == 202 && "$(campo "$r" nuevo)" == false ]] && echo si || echo no)"

r="$(enviar_datagrama "$(datagrama SM-0003 INVENTADO 500)")"
revisar "datagrama invalido -> 400 con motivos" "$( [[ "$(codigo "$r")" == 400 ]] && grep -q motivos <<< "$r" && echo si || echo no)"

inicio_ms=$(date +%s%3N)
r="$(enviar_datagrama "$(datagrama SM-0004 LAST_GASP 0)")"
alarma="$(campo "$r" alarma_id)"
revisar "LAST_GASP -> 202 con alarma ${alarma:-?}" "$( [[ "$(codigo "$r")" == 202 && -n "$alarma" && "$alarma" != null ]] && echo si || echo no)"
llego=no
for _ in $(seq 1 50); do
    if grep -q "\"id\":$alarma," "$sse" 2>/dev/null; then llego=si; break; fi
    sleep 0.1
done
revisar "el operador de MT-01 recibe la alarma por SSE ($(( $(date +%s%3N) - inicio_ms )) ms)" "$llego"

r="$(enviar "/api/alarmas/$alarma" '{"atendida_por":"humo"}' PATCH "$operador")"
revisar "atender la alarma -> 200 ATENDIDA" "$( [[ "$(codigo "$r")" == 200 && "$(campo "$r" estado)" == ATENDIDA ]] && echo si || echo no)"
r="$(enviar "/api/alarmas/$alarma" '{"atendida_por":"otro"}' PATCH "$operador")"
revisar "atenderla otra vez -> 409" "$( [[ "$(codigo "$r")" == 409 ]] && echo si || echo no)"

r="$(enviar /api/balance/ejecutar '{"meses":[1],"transformadores":["T-101"]}' POST "$analista")"
if [[ "$(codigo "$r")" == 202 ]]; then
    estado=EN_CURSO
    for _ in $(seq 1 60); do
        estado="$(campo "$(curl -s -H "Authorization: Bearer $analista" "$M/api/balance/ejecucion" || true)" estado)"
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
