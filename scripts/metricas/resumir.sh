#!/usr/bin/env bash
# Limpia y resume las corridas de resultados/<destino>/<escenario>/ (docs/specs/09) en
# resultados/resumen.csv, una fila por corrida:
#   destino,escenario,tasa_pedida,tasa_real,enviados,aceptados,rechazados_400,no_autorizados_401,
#   saturados_503,sin_respuesta,exito_pct,perdida_pct,p50_ms,p95_ms,p99_ms,max_ms,
#   con_reintentos,carga_antes,carga_despues
#
# Limpieza: se descartan filas mal formadas (no 6 columnas o latencia no numerica) y se
# cuentan aparte. "Exito" = 202 (aceptado = persistido, AC-07-1); "perdida" = lo que no
# llego a confirmarse tras los reintentos (codigo 0 o 503 final). Los 400/401 son rechazos
# del contrato, no perdidas. La latencia es la del envio completo, reintentos incluidos.
#
#   bash scripts/metricas/resumir.sh            # escribe resultados/resumen.csv
set -euo pipefail
RAIZ="$(cd "$(dirname "$0")/../.." && pwd)"
SALIDA="$RAIZ/resultados/resumen.csv"

echo "destino,escenario,tasa_pedida,tasa_real,enviados,aceptados,rechazados_400,no_autorizados_401,saturados_503,sin_respuesta,descartadas_mal_formadas,exito_pct,perdida_pct,p50_ms,p95_ms,p99_ms,max_ms,con_reintentos,carga_antes,carga_despues" > "$SALIDA"

for dir in "$RAIZ"/resultados/*/*/; do
    [[ -f "$dir/envios.csv" ]] || continue
    destino="$(basename "$(dirname "$dir")")"; escenario="$(basename "$dir")"
    # "tasa pedida=24,00 msg/s, tasa real=24,01 msg/s" (coma o punto decimal segun el locale).
    pedida="$(grep -m1 -oE 'pedida=[0-9]+[.,][0-9]+' "$dir/simulador.txt" | cut -d= -f2 | tr ',' '.' || true)"
    real="$(grep -m1 -oE 'real=[0-9]+[.,][0-9]+' "$dir/simulador.txt" | cut -d= -f2 | tr ',' '.' || true)"
    # En corridas saturadas los errores pueden partir esa linea: la tasa pedida sale del nombre
    # del escenario (E2-1000 -> 1000; E1/E4 -> 24).
    if [[ -z "$pedida" ]]; then
        [[ "$escenario" =~ -([0-9]+)$ ]] && pedida="${BASH_REMATCH[1]}.00" || pedida="24.00"
    fi
    tasas="${pedida},${real:-?}"
    carga_a="$(awk '/^antes/{sub(/carga=/,"",$3); print $3}' "$dir/carga.txt")"
    carga_d="$(awk '/^despues/{sub(/carga=/,"",$3); print $3}' "$dir/carga.txt")"
    # Latencias validas ordenadas (para percentiles) + conteos por codigo.
    awk -F, 'NR>1 && NF==6 && $4 ~ /^[0-9]+$/ {print $4}' "$dir/envios.csv" | sort -n > "$dir/.lat"
    awk -F, -v destino="$destino" -v esc="$escenario" -v tasas="$tasas" -v ca="$carga_a" -v cd="$carga_d" \
        -v latfile="$dir/.lat" '
        NR==1 {next}
        NF!=6 || $4 !~ /^[0-9]+$/ {malas++; next}
        {n++; c[$3]++; if ($5 > 0) reint++}
        END {
            m=0; while ((getline v < latfile) > 0) lat[++m]=v
            split(tasas, t, ",")
            ok=c["202"]+0; perd=(c["0"]+0)+(c["503"]+0)
            printf "%s,%s,%s,%s,%d,%d,%d,%d,%d,%d,%d,%.2f,%.2f,%s,%s,%s,%s,%d,%s,%s\n",
                destino, esc, t[1], t[2], n, ok, c["400"]+0, c["401"]+0, c["503"]+0, c["0"]+0, malas+0,
                n ? 100*ok/n : 0, n ? 100*perd/n : 0,
                lat[int(0.50*m)+(0.50*m>int(0.50*m))], lat[int(0.95*m)+(0.95*m>int(0.95*m))],
                lat[int(0.99*m)+(0.99*m>int(0.99*m))], lat[m], reint+0, ca, cd
        }' "$dir/envios.csv" >> "$SALIDA"
    rm -f "$dir/.lat"
done
column -s, -t < "$SALIDA" 2>/dev/null || cat "$SALIDA"
