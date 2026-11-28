# 06 – Analítica: balance de energía anual

## Método (D-07)
Por transformador y mes: energía_macro = max − min de `cumulative_kwh` del macro; energía_medidores = Σ (max − min) de cada medidor del transformador. Pérdida % = (macro − medidores) / macro × 100. Clase **ALTO_RIESGO** si pérdida > 10 % (D-08); si no, NORMAL. Se calcula **por mes** y por transformador Tk y por circuito Cj (circuito = suma de sus transformadores); el anual es la suma de los 12 meses.

**Hurto/fuga continuo (D-13, a confirmar):** un transformador o circuito es *crítico continuo* si supera el umbral en ≥ 3 meses consecutivos. Se guarda en `hallazgo_critico`.

**Fuente de datos (D-14):** el CUC incluye *Cargar históricos* como caso de uso del Admin, así que el análisis consulta las particiones cargadas en PostgreSQL (no los CSV). Lo que falta confirmar es el espacio en disco y cuántos meses alcanzan a cargarse a tiempo.

## Correspondencia con el CUC (Estimar balance y pérdidas mensuales)
| Caso de uso incluido | Método en `CalculadorBalance` |
|---|---|
| Consultar transformadores y lecturas del piloto | `leerPiloto(mes)` + `GET /api/transformadores/{id}/lecturas` |
| Obtener energía inyectada por mes | `energiaInyectada(macro, mes)` |
| Sumar energía consumida por mes | `energiaConsumida(transformador, mes)` |
| Calcular balance de energía | `balance(tk, mes)` |
| Calcular porcentaje de pérdidas no técnicas | `porcentajePerdida(tk, mes)` |
| Consolidar por circuito | `consolidarCircuito(cj, mes)` |
| Persistir resultados de balance y pérdidas | repositorio de `balance_*` |
| Consultar resultados (extend, punto *resultados disponibles*) | `GET /api/balance/resultados` |

## Requisitos
- RF-20 Resultado por transformador: energía macro, energía medidores, pérdida kWh y %, clase.
- RF-21 Validación contra el balance de referencia (960 filas: 918 NORMAL, 42 ALTO RIESGO); confirmar con la cabecera del CSV si la granularidad es transformador-mes.
- RF-22 Monolito: recorrido secuencial. Distribuido: ver 07 (Master-Worker por mes).
- RF-23 Se mide tiempo total, CPU y RAM pico de cada ejecución.
- RF-24 Resultados en `balance_mensual`, `balance_circuito_mensual` y `hallazgo_critico`.
- RF-24b Modo demo: calcular un subconjunto (p. ej. 1 mes o 5 transformadores) para la sustentación en vivo, además del año completo ya medido.

## AC
- AC-06-1 Coincidencia ≥ 99 % de clases con la referencia; diferencias de pérdida % ≤ 0,05 pp.
- AC-06-2 Los dos modos (monolito/distribuido) producen resultados idénticos.
- AC-06-3 El resultado queda consultable desde la API (08).
