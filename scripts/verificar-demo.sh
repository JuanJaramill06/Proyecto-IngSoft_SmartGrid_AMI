#!/usr/bin/env bash
source "$(dirname "$0")/comun.sh"

destino="${1:-}"
[[ "$destino" == monolito || "$destino" == distribuido ]] || fallo "uso: verificar-demo.sh monolito|distribuido"
DESPLIEGUE="$RAIZ/despliegue/$destino"
exigir_env "$DESPLIEGUE"
if [[ "$destino" == monolito ]]; then M=http://127.0.0.1:18081; else M=http://127.0.0.1:18080; fi
CLAVE="${SMARTGRID_DEMO_CLAVE:-demo-$(openssl rand -hex 6)}"
fallas=0
revisar() { if [[ "$2" == si ]]; then ok "$1"; else printf '\033[1;31mFALLA\033[0m %s\n' "$1"; fallas=$((fallas+1)); fi; }
campo() { sed -n "s/.*\"$2\":\"\{0,1\}\([^\",}]*\).*/\1/p" <<< "$1" | head -1; }
http() { curl -s -o /dev/null -w '%{http_code}' "$@"; }

info "verificando $destino en $M"

revisar "/salud responde UP" "$( [[ "$(campo "$(curl -s "$M/salud")" estado)" == UP ]] && echo si || echo no)"
revisar "/operacion.html se sirve (200)" "$( [[ "$(http "$M/operacion.html")" == 200 ]] && echo si || echo no)"

bash "$RAIZ/scripts/crear-usuario.sh" "despliegue/$destino" admin-demo "$CLAVE" ADMIN > /dev/null
bash "$RAIZ/scripts/crear-usuario.sh" "despliegue/$destino" operador-demo "$CLAVE" OPERADOR > /dev/null
login() { campo "$(curl -s -X POST "$M/api/auth/login" -H 'Content-Type: application/json' \
    -d "{\"nombre\":\"$1\",\"clave\":\"$CLAVE\"}")" token; }
admin="$(login admin-demo)"; operador="$(login operador-demo)"
revisar "inicio de sesion de admin-demo y operador-demo" "$( [[ -n "$admin" && -n "$operador" ]] && echo si || echo no)"
for c in MT-01 MT-02 MT-03 MT-04; do
    curl -s -o /dev/null -X PUT "$M/api/asignaciones" -H "Authorization: Bearer $admin" \
        -H 'Content-Type: application/json' -d "{\"usuario\":\"operador-demo\",\"circuito\":\"$c\"}"
done
AUT=(-H "Authorization: Bearer $operador")

zonas="$(curl -s "${AUT[@]}" "$M/api/zonas/asignadas")"
revisar "el operador ve sus 4 circuitos" "$( [[ "$(grep -o '"circuito_id"' <<< "$zonas" | wc -l)" -ge 4 ]] && echo si || echo no)"
detalle="$(curl -s "${AUT[@]}" "$M/api/circuitos/MT-01")"
revisar "detalle de MT-01 con sus 20 transformadores" "$( [[ "$(grep -o '"lat"' <<< "$detalle" | wc -l)" -eq 20 ]] && echo si || echo no)"
mapa="$(curl -s "${AUT[@]}" "$M/api/mapa/transformadores")"
revisar "mapa con las 80 ubicaciones" "$( [[ "$(grep -o '"lat":[0-9-]' <<< "$mapa" | wc -l)" -eq 80 ]] && echo si || echo no)"

sse="$(mktemp)"
curl -sN --max-time 40 "$M/api/alarmas/stream?token=$operador" > "$sse" &
pid_sse=$!
trap 'kill $pid_sse 2>/dev/null || true; rm -f "$sse"' EXIT
sleep 2
if [[ "$destino" == monolito ]]; then
    clave_sm="$(grep -E '^SMARTGRID_CLAVE_MEDIDORES=' "$DESPLIEGUE/.env" | cut -d= -f2-)"
    curl -s -o /dev/null -X POST "$M/api/datagramas" -H 'Content-Type: application/json' -H "X-Device-Key: $clave_sm" \
        -d "{\"meter_id\":\"SM-0001\",\"transformer_id\":\"T-101\",\"timestamp\":\"$(date -u +%FT%TZ)\",\"voltage_rms\":0,\"active_power\":0,\"cumulative_kwh\":1,\"event_code\":\"LAST_GASP\"}"
else
    ( cd "$(mktemp -d)" && bash "$RAIZ/scripts/distribuido/simular.sh" --tasa 1 --duracion 1 --medidores 1 \
        --macros 0 --pct-criticos 1 --id-corrida demo > /dev/null 2>&1 )
fi
id=""
for _ in $(seq 1 30); do id="$(grep -o '"id":[0-9]*' "$sse" | head -1 | cut -d: -f2)"; [[ -n "$id" ]] && break; sleep 1; done
revisar "el critico llega en vivo a la pantalla del operador (SSE)" "$( [[ -n "$id" ]] && echo si || echo no)"

if [[ -n "$id" ]]; then
    a="$(curl -s -X PATCH "${AUT[@]}" -H 'Content-Type: application/json' -d '{"atendida_por":"operador-demo"}' "$M/api/alarmas/$id")"
    revisar "atender la alarma $id -> ATENDIDA" "$( [[ "$(campo "$a" estado)" == ATENDIDA ]] && echo si || echo no)"
    n="$(curl -s -X PATCH "${AUT[@]}" -H 'Content-Type: application/json' -d '{"atendida_por":"operador-demo"}' "$M/api/alarmas/$id/normalizada")"
    revisar "normalizarla -> NORMALIZADA" "$( [[ "$(campo "$n" estado)" == NORMALIZADA ]] && echo si || echo no)"
fi

echo
if (( fallas == 0 )); then ok "demo de $destino lista: $M/operacion.html  (usuario operador-demo o admin-demo, clave: $CLAVE)"
else fallo "$fallas verificaciones fallaron en $destino"; fi
