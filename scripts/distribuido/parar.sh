#!/usr/bin/env bash
# Detiene el distribuido. Por defecto CONSERVA los datos (volumenes de PostgreSQL e IceGrid).
#
#   bash scripts/distribuido/parar.sh                 # detener, conservando la base
#   bash scripts/distribuido/parar.sh --borrar-datos  # detener y borrar todo (pide confirmacion)
source "$(dirname "$0")/../comun.sh"

DESPLIEGUE="$RAIZ/despliegue/distribuido"

if [[ "${1:-}" == "--borrar-datos" ]]; then
    read -r -p "Esto borra TODA la base y el registro de IceGrid del distribuido. Escriba BORRAR: " respuesta
    [[ "$respuesta" == "BORRAR" ]] || fallo "cancelado"
    info "deteniendo y borrando los volumenes de datos"
    docker compose --project-directory "$DESPLIEGUE" down -v
else
    info "deteniendo (la base y el registro de IceGrid se conservan)"
    docker compose --project-directory "$DESPLIEGUE" down
fi
ok "smartgrid_dist detenido"
