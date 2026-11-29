#!/usr/bin/env bash
# Carga el listado de red (circuitos, transformadores, medidores) desde el dataset montado en
# /datos (CUC "Cargar listado red", RF-09) usando el propio endpoint de servidor-aplicacion
# (a diferencia del monolito, aqui no hace falta reiniciar: POST /api/admin/carga/listado-red
# ya recarga la topologia en memoria, RF-33), y despues los eventos de cuadrillas (RF-34) con
# psql directo contra postgres, igual que scripts/monolito/cargar-red.sh (es solo SQL/COPY
# sobre /cargas y /datos, que estan montados igual en los dos despliegues).
# Es idempotente: se puede correr de nuevo sin duplicar nada.
#
#   bash scripts/distribuido/cargar-red.sh
source "$(dirname "$0")/../comun.sh"

DESPLIEGUE="$RAIZ/despliegue/distribuido"
exigir_env "$DESPLIEGUE"

# psql dentro del contenedor (igual que scripts/monolito/cargar-red.sh).
psql_en_contenedor() {
    docker compose --project-directory "$DESPLIEGUE" exec -T postgres \
        sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 "$@"' psql "$@" < /dev/null
}

puerto="$(grep -E '^SMARTGRID_NGINX_PUERTO_HOST=' "$DESPLIEGUE/.env" 2>/dev/null | cut -d= -f2 || true)"
M="${SMARTGRID_DISTRIBUIDO_URL:-http://127.0.0.1:${puerto:-18080}}"

# CARGAS_EJECUTAR es del rol ADMIN (ProxyProteccionApi, RF-31/D-32): se necesita una sesion.
campo() { sed -n "s/.*\"$2\":\"\{0,1\}\([^\",}]*\).*/\1/p" <<< "$1" | head -1; }
bash "$RAIZ/scripts/crear-usuario.sh" despliegue/distribuido admin-cargas clave-de-carga-12345 ADMIN > /dev/null
token="$(campo "$(curl -s -X POST "$M/api/auth/login" -H 'Content-Type: application/json' \
    -d '{"nombre":"admin-cargas","clave":"clave-de-carga-12345"}')" token)"
[[ -n "$token" ]] || fallo "no se pudo iniciar sesion como admin-cargas"

info "cargando listado de red ($M/api/admin/carga/listado-red)"
respuesta="$(curl -s -w ' %{http_code}' -X POST -H "Authorization: Bearer $token" "$M/api/admin/carga/listado-red")"
codigo="${respuesta##* }"
cuerpo="${respuesta% *}"
[[ "$codigo" == 200 ]] || fallo "la carga del listado de red fallo (HTTP $codigo): $cuerpo"
ok "listado de red cargado: $cuerpo"

info "cargando eventos de cuadrillas (db/cargas/eventos_cuadrillas.sql, RF-34)"
psql_en_contenedor -q -f /cargas/eventos_cuadrillas.sql
eventos_cuadrilla="$(psql_en_contenedor -At -c "SELECT count(*) FROM evento WHERE origen = 'CUADRILLA'")"
ok "eventos de cuadrilla cargados: $eventos_cuadrilla"
