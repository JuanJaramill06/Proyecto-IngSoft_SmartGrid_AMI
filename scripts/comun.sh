#!/usr/bin/env bash
# Funciones comunes de los scripts de operacion (RF-41). Se cargan con:
#   source "$(dirname "$0")/../comun.sh"
# Pensados para correr DENTRO del PC del laboratorio (D-25), sin sudo (RNF-12).

set -euo pipefail

# Raiz del repositorio (este archivo vive en <raiz>/scripts/).
RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

info()  { printf '\033[1;34m==>\033[0m %s\n' "$*"; }
ok()    { printf '\033[1;32m ok\033[0m %s\n' "$*"; }
fallo() { printf '\033[1;31merror:\033[0m %s\n' "$*" >&2; exit 1; }

# exigir_env <carpeta del despliegue>: el .env con la clave debe existir (RNF-02).
exigir_env() {
    local carpeta="$1"
    [[ -f "$carpeta/.env" ]] || fallo "falta $carpeta/.env: copie .env.ejemplo a .env y ponga SMARTGRID_DB_PASSWORD"
    grep -Eq '^SMARTGRID_DB_PASSWORD=.+' "$carpeta/.env" || fallo "SMARTGRID_DB_PASSWORD esta vacio en $carpeta/.env"
}

# esperar_sano <carpeta> <segundos> <servicio...>: espera a que los servicios esten "healthy".
esperar_sano() {
    local carpeta="$1" limite="$2"; shift 2
    local inicio=$SECONDS
    while true; do
        local todos=1
        for servicio in "$@"; do
            local salud
            salud="$(docker compose --project-directory "$carpeta" ps --format '{{.Health}}' "$servicio" 2>/dev/null || true)"
            [[ "$salud" == "healthy" ]] || todos=0
        done
        if (( todos )); then
            ok "sanos en $((SECONDS - inicio)) s: $*"
            return 0
        fi
        (( SECONDS - inicio < limite )) || fallo "no quedaron sanos en ${limite} s: $* (vea: docker compose logs)"
        sleep 2
    done
}
