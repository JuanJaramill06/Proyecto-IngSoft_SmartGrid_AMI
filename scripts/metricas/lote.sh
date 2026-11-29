#!/usr/bin/env bash
# Lote completo de metricas (docs/specs/09): distribuido y luego monolito, mismos escenarios,
# misma semilla. Pensado para correr con nohup (el SSH al laboratorio se corta):
#
#   nohup bash scripts/metricas/lote.sh > resultados/lote.log 2>&1 < /dev/null &
#
# Escenarios (duraciones recortadas por el tiempo disponible el dia de la entrega):
#   E1        carga sostenida 24 dg/s, 180 s            (latencia base, exito)
#   E2-250/1000/2500  escalera de rafaga, 60 s cada uno  (throughput, rechazo, perdida)
#   E4        solo distribuido: 24 dg/s 120 s, consumidor-0 caido 10 s a los 30 s (AC-07-2)
set -uo pipefail
RAIZ="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$RAIZ"
CORRER="bash scripts/metricas/correr.sh"
log() { echo "[$(date -u +%FT%TZ)] $*"; }

escalera() {
    local d="$1"
    $CORRER "$d" E1 --tasa 24 --duracion 180
    for t in 250 1000 2500; do $CORRER "$d" "E2-$t" --tasa "$t" --duracion 60; sleep 20; done
}

log "=== distribuido ==="
escalera distribuido

log "E4: consumidor-0 caido 10 s durante la carga"
( sleep 30
  docker exec smartgrid_dist-icegrid-1 sh -c 'icegridadmin --Ice.Config=/app/datos-icegrid/nodo.cfg -e "server disable consumidor-0" -e "server stop consumidor-0"' 2>&1 | grep -v warning
  log "consumidor-0 detenido"; sleep 10
  docker exec smartgrid_dist-icegrid-1 sh -c 'icegridadmin --Ice.Config=/app/datos-icegrid/nodo.cfg -e "server enable consumidor-0" -e "server start consumidor-0"' 2>&1 | grep -v warning
  log "consumidor-0 de vuelta" ) &
$CORRER distribuido E4 --tasa 24 --duracion 120
wait
sleep 20
docker compose --project-directory despliegue/distribuido exec -T postgres sh -c \
    'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -F, -c "SELECT estado, count(*) FROM outbox_critico GROUP BY 1" \
     -c "SELECT count(*), count(DISTINCT (meter_id, ts, event_code)) FROM alarma"' < /dev/null \
    > resultados/distribuido/E4/criticos.txt
log "E4 criticos: $(tr '\n' ' ' < resultados/distribuido/E4/criticos.txt)"

log "=== cambio a monolito ==="
bash scripts/distribuido/parar.sh
bash scripts/monolito/arrancar.sh
escalera monolito

log "=== fin del lote ==="
