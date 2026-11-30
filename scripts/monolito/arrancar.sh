#!/usr/bin/env bash
source "$(dirname "$0")/../comun.sh"

DESPLIEGUE="$RAIZ/despliegue/monolito"
exigir_env "$DESPLIEGUE"

if docker ps --format '{{.Names}}' | grep -q '^smartgrid_dist-'; then
    fallo "el distribuido (smartgrid_dist) esta corriendo; detengalo antes de levantar el monolito"
fi

info "construyendo y levantando smartgrid_mono"
docker compose --project-directory "$DESPLIEGUE" up -d --build
esperar_sano "$DESPLIEGUE" 180 postgres monolito

puerto="$(grep -E '^SMARTGRID_MONOLITO_PUERTO_HOST=' "$DESPLIEGUE/.env" | cut -d= -f2 || true)"
puerto="${puerto:-18081}"
info "salud: $(curl -s "http://127.0.0.1:$puerto/salud")"
echo
info "si la base es nueva, cargue el listado de red: bash scripts/monolito/cargar-red.sh"
