#!/usr/bin/env bash
source "$(dirname "$0")/../comun.sh"

DESPLIEGUE="$RAIZ/despliegue/monolito"

info "contenedores"
docker compose --project-directory "$DESPLIEGUE" ps --format 'table {{.Service}}\t{{.Status}}\t{{.Ports}}'

puerto="$(grep -E '^SMARTGRID_MONOLITO_PUERTO_HOST=' "$DESPLIEGUE/.env" 2>/dev/null | cut -d= -f2 || true)"
info "salud: $(curl -s "http://127.0.0.1:${puerto:-18081}/salud" || echo 'sin respuesta')"

ids="$(docker compose --project-directory "$DESPLIEGUE" ps -q)"
if [[ -n "$ids" ]]; then
    info "consumo (limites: postgres 1,5 CPU / 6 GB, monolito 2,3 CPU / 5,6 GB)"
    docker stats --no-stream --format 'table {{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}' $ids
fi

info "carga de la maquina (1, 5, 15 min): $(cut -d' ' -f1-3 /proc/loadavg) con $(nproc) hilos; sesiones: $(who | wc -l)"
