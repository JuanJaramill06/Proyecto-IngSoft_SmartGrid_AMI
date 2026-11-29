#!/usr/bin/env bash
# Prueba de humo del distribuido DESPLEGADO: lo que se puede recorrer por HTTP (salud, SSE,
# balance anual vía maestro-analitica). La ingesta real (RF-01/RF-02) entra por ICE (D-26,
# simulador -> receptor-datagramas), no por HTTP: sin un cliente ICE de linea de comandos,
# ese tramo no lo cubre este script (se prueba con el simulador o con los tests de
# IceGridReceptorTest/EmisorConfiableTest). Sirve antes de cada corrida de metricas (09).
#
#   bash scripts/distribuido/humo.sh
#   SMARTGRID_DISTRIBUIDO_URL=http://127.0.0.1:18080 bash scripts/distribuido/humo.sh
#
# Requiere el distribuido arriba y el listado de red cargado (cargar-red.sh).
source "$(dirname "$0")/../comun.sh"

DESPLIEGUE="$RAIZ/despliegue/distribuido"
puerto="$(grep -E '^SMARTGRID_NGINX_PUERTO_HOST=' "$DESPLIEGUE/.env" 2>/dev/null | cut -d= -f2 || true)"
M="${SMARTGRID_DISTRIBUIDO_URL:-http://127.0.0.1:${puerto:-18080}}"

pasan=0
fallan=0
revisar() {
    if [[ "$2" == "si" ]]; then
        ok "$1"; pasan=$((pasan + 1))
    else
        printf '\033[1;31mFALLA\033[0m %s\n' "$1"; fallan=$((fallan + 1))
    fi
}

campo() { sed -n "s/.*\"$2\":\"\{0,1\}\([^\",}]*\).*/\1/p" <<< "$1" | head -1; }

# enviar <ruta> <json> [metodo] [token] -> "<cuerpo> <codigo HTTP>"
enviar() {
    local auth=(); [[ -n "${4:-}" ]] && auth=(-H "Authorization: Bearer $4")
    curl -s -X "${3:-POST}" "$M$1" -H 'Content-Type: application/json' "${auth[@]}" -d "$2" -w ' %{http_code}' || true
}
codigo() { awk '{print $NF}' <<< "$1"; }

# token_de <nombre> <rol>: crea (si no existe) un usuario de prueba y devuelve su token
# (ProxyProteccionApi exige sesion en usuarios/alarmas/balance, RF-31/D-32).
token_de() {
    bash "$RAIZ/scripts/crear-usuario.sh" despliegue/distribuido "$1" clave-de-humo-12345 "$2" > /dev/null
    campo "$(curl -s -X POST "$M/api/auth/login" -H 'Content-Type: application/json' \
        -d "{\"nombre\":\"$1\",\"clave\":\"clave-de-humo-12345\"}")" token
}

info "distribuido en $M"

info "creando usuarios de prueba (admin, operador y analista) para las llamadas protegidas (D-32)"
admin="$(token_de "humo-admin-$$" ADMIN)"
operador="$(token_de "humo-operador-$$" OPERADOR)"
analista="$(token_de "humo-analista-$$" ANALISTA)"

# 1. Salud (RNF-03, publico): base, red y (de paso) que nginx llega hasta servidor-aplicacion.
salud="$(curl -s "$M/salud" || true)"
revisar "/salud responde UP" "$( [[ "$(campo "$salud" estado)" == "UP" ]] && echo si || echo no)"
transformadores="$(campo "$salud" transformadores)"
revisar "la red esta cargada (${transformadores:-0} transformadores)" "$( (( ${transformadores:-0} > 0 )) && echo si || echo no)"

# 2. Suscripcion SSE (Observer, igual API que el monolito, RF-13; ALARMAS_CONSULTAR es OPERADOR).
sse="$(mktemp)"
curl -sN --max-time 15 -H "Authorization: Bearer $operador" "$M/api/alarmas/stream" > "$sse" &
pid_sse=$!
trap 'kill $pid_sse 2>/dev/null || true; rm -f "$sse"' EXIT
sleep 1
revisar "la suscripcion SSE queda abierta" "$(kill -0 $pid_sse 2>/dev/null && echo si || echo no)"

# 3. CRUD de usuarios (spec 08 P1, USUARIOS_ADMINISTRAR es ADMIN).
r="$(enviar /api/usuarios "{\"nombre\":\"humo-$$\",\"clave\":\"clave-de-prueba\",\"rol\":\"OPERADOR\"}" POST "$admin")"
revisar "crear usuario de prueba -> 201" "$( [[ "$(codigo "$r")" == 201 ]] && echo si || echo no)"

# 4. Balance distribuido (RF-22/RF-28), vía maestro-analitica (Broker, D-20/D-21; rol ANALISTA).
r="$(enviar /api/balance/ejecutar '{"meses":[1]}' POST "$analista")"
if [[ "$(codigo "$r")" == 202 ]]; then
    estado=EN_CURSO
    for _ in $(seq 1 60); do
        estado="$(campo "$(curl -s -H "Authorization: Bearer $analista" "$M/api/balance/ejecucion" || true)" estado)"
        [[ "$estado" != EN_CURSO ]] && break
        sleep 1
    done
    revisar "balance distribuido termina ($estado)" "$( [[ "$estado" == COMPLETADA ]] && echo si || echo no)"
else
    revisar "balance distribuido se lanza (HTTP $(codigo "$r"); 409 = ya habia uno en curso)" no
fi

echo
if (( fallan == 0 )); then
    ok "prueba de humo: $pasan de $pasan pasan"
else
    fallo "prueba de humo: $fallan de $((pasan + fallan)) fallan"
fi
