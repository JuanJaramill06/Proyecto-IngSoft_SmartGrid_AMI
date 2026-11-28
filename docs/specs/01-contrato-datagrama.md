# 01 – Contrato del datagrama y catálogo de eventos

## Datagrama (JSON, UTF-8)
```json
{"meter_id":"SM-0001","transformer_id":"T-101","timestamp":"2025-01-01T00:00:30",
 "voltage_rms":119.6,"active_power":0.863,"cumulative_kwh":4411.13,"event_code":"NORMAL"}
```
| Campo | Tipo | Regla |
|---|---|---|
| meter_id | string | `SM-\d{4}` (medidor), `MACRO-T-\d{3}` (macromedidor) o `TERM-\d{3}` (terminal portátil de campo) |
| transformer_id | string | `T-\d{3}`, debe existir |
| timestamp | ISO-8601 | no nulo; futuro > 5 min → rechazo |
| voltage_rms | decimal | 0–400 |
| active_power | decimal | ≥ 0 |
| cumulative_kwh | decimal | ≥ 0 (una secuencia decreciente no se rechaza: el análisis la reporta como anomalía) |
| event_code | enum | ver catálogo |

## Catálogo de eventos
NORMAL, VOLTAGE_SAG, OVERLOAD (solo macros), TAMPER_ALARM, LAST_GASP.
Críticos: LAST_GASP, TAMPER_ALARM, OVERLOAD. El catálogo es administrable (RF de administración, ver 08).

El tipo de dispositivo se deduce del prefijo de `meter_id` (el contrato R12 no cambia).

## Flujo según el CUC
- **Transmitir telemetría** (medidor, macromedidor): Extraer campos (punto de extensión *formato verificado*) → Combinar datos de red (enriquecer con circuito, zona y macro del transformador desde la topología) → Persistir datagrama → Actualizar estado.
- **Registrar evento** (transformador, técnico de cuadrilla, terminal de campo, medidor): datagrama con `event_code` distinto de NORMAL; se valida contra la lista de eventos (Consultar lista de eventos) → Persistir evento → Actualizar estado → si es crítico, Registrar alarma.
- **Descartar datagrama inválido**: extiende a Extraer campos; se cuenta y se registra el motivo.

## Requisitos
- RF-01b Combinar datos de red: añadir `circuito_id` y `zona` a cada datagrama aceptado usando la topología cargada en memoria (sin consulta a BD por mensaje).
- RF-01c Un `event_code` fuera de la lista de eventos activa se rechaza como inválido.
- RF-01 Validar cada campo; datagrama inválido → rechazo con motivo (no se persiste).
- RF-02 Idempotencia por `(meter_id, timestamp)`: duplicado se descarta sin error.
- RF-03 Clasificar crítico/no crítico según catálogo vigente.
- RF-04 Respuesta de ingesta: 202 (aceptado), 400 (inválido), 503 (saturado).

## AC
- AC-01-1 100 % de campos inválidos de un set de 30 casos son rechazados.
- AC-01-2 Reenviar el mismo datagrama 2 veces deja 1 fila.
- AC-01-3 Un evento crítico se identifica como tal en ≤ 1 ms de CPU de dominio.
