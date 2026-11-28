#!/usr/bin/env bash
# Detiene el monolito. Por defecto CONSERVA los datos (volumen de PostgreSQL).
#
#   bash scripts/monolito/parar.sh                 # detener, conservando la base
#   bash scripts/monolito/parar.sh --borrar-datos  # detener y borrar la base (pide confirmacion)
source "$(dirname "$0")/../comun.sh"

DESPLIEGUE="$RAIZ/despliegue/monolito"

if [[ "${1:-}" == "--borrar-datos" ]]; then
    read -r -p "Esto borra TODA la base del monolito (lecturas, alarmas, balance). Escriba BORRAR: " respuesta
    [[ "$respuesta" == "BORRAR" ]] || fallo "cancelado"
    info "deteniendo y borrando el volumen de datos"
    docker compose --project-directory "$DESPLIEGUE" down -v
else
    info "deteniendo (la base se conserva)"
    docker compose --project-directory "$DESPLIEGUE" down
fi
ok "smartgrid_mono detenido"
