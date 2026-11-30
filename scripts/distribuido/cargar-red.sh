#!/usr/bin/env bash
source "$(dirname "$0")/../comun.sh"

DESPLIEGUE="$RAIZ/despliegue/distribuido"
exigir_env "$DESPLIEGUE"

psql_en_contenedor() {
    docker compose --project-directory "$DESPLIEGUE" exec -T postgres \
        sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 "$@"' psql "$@" < /dev/null
}

puerto="$(grep -E '^SMARTGRID_NGINX_PUERTO_HOST=' "$DESPLIEGUE/.env" 2>/dev/null | cut -d= -f2 || true)"
M="${SMARTGRID_DISTRIBUIDO_URL:-http://127.0.0.1:${puerto:-18080}}"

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
