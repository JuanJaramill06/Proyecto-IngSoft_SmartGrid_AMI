#!/usr/bin/env bash
# Corre UN escenario de metricas (docs/specs/09) contra el despliegue que este arriba y deja,
# junto al CSV del simulador, la carga del PC antes y despues (D-24/D-25: el laboratorio es
# compartido; el informe declara la carga de cada corrida).
#
#   bash scripts/metricas/correr.sh monolito    E1 --tasa 24 --duracion 180
#   bash scripts/metricas/correr.sh distribuido E2-1000 --tasa 1000 --duracion 60
#
# Siempre con los mismos dispositivos y semilla (640 medidores, 80 macros, 2 % criticos,
# semilla 42) para que monolito y distribuido reciban la misma carga. Resultado en
#   resultados/<destino>/<escenario>/  (envios.csv, carga.txt, simulador.txt)
source "$(dirname "$0")/../comun.sh"

destino="${1:-}"; escenario="${2:-}"; shift 2 || true
[[ "$destino" == monolito || "$destino" == distribuido ]] && [[ -n "$escenario" ]] \
    || fallo "uso: correr.sh monolito|distribuido <escenario> --tasa N --duracion S [mas flags]"

SALIDA="$RAIZ/resultados/$destino/$escenario"
mkdir -p "$SALIDA"
COMUNES=(--medidores 640 --macros 80 --pct-criticos 0.02 --semilla 42 --id-corrida "$escenario")

muestra() { printf '%s %s carga=%s procesos=%s\n' "$1" "$(date -u +%FT%TZ)" \
    "$(cut -d' ' -f1-3 /proc/loadavg)" \
    "$(ps -eo pcpu,args --sort=-pcpu --no-headers | awk '$1>=20{printf "%s(%s%%) ", substr($2,1,40), $1}')"; }

muestra antes > "$SALIDA/carga.txt"
cd "$SALIDA"
if [[ "$destino" == distribuido ]]; then
    bash "$RAIZ/scripts/distribuido/simular.sh" "${COMUNES[@]}" "$@" > simulador.txt 2>&1
else
    set -a; source "$RAIZ/despliegue/monolito/.env"; set +a
    java -jar "$RAIZ/src/simulador-ami/target/simulador-ami-1.0.0-ejecutable.jar" \
        --destino http://127.0.0.1:18081 "${COMUNES[@]}" "$@" > simulador.txt 2>&1
fi
muestra despues >> "$SALIDA/carga.txt"
mv "metricas/envios-$escenario.csv" envios.csv && rmdir metricas
ok "$destino/$escenario: $(grep -o 'tasa real=.*' simulador.txt)"
cat carga.txt
