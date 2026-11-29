#!/usr/bin/env bash
# Levanta el distribuido (despliegue/distribuido) y espera a que todo este sano.
# AC-10-1: todo sano en menos de 3 minutos.
#
#   bash scripts/distribuido/arrancar.sh
source "$(dirname "$0")/../comun.sh"

DESPLIEGUE="$RAIZ/despliegue/distribuido"
exigir_env "$DESPLIEGUE"

# RNF-01: monolito y distribuido no se miden a la vez.
if docker ps --format '{{.Names}}' | grep -q '^smartgrid_mono-'; then
    fallo "el monolito (smartgrid_mono) esta corriendo; detengalo antes de levantar el distribuido"
fi

info "construyendo y levantando smartgrid_dist"
docker compose --project-directory "$DESPLIEGUE" up -d --build
esperar_sano "$DESPLIEGUE" 180 postgres icegrid servidor-aplicacion

puerto="$(grep -E '^SMARTGRID_NGINX_PUERTO_HOST=' "$DESPLIEGUE/.env" | cut -d= -f2 || true)"
puerto="${puerto:-18080}"
info "salud: $(curl -s "http://127.0.0.1:$puerto/salud")"
echo
info "si la base es nueva, cargue el listado de red: bash scripts/distribuido/cargar-red.sh"
