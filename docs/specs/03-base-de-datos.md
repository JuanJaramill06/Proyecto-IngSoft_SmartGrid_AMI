# 03 – Base de datos (PostgreSQL 16)

## Tablas
- `lectura` (particionada por RANGE de `ts`, una partición por mes 2025-01…2025-12): `meter_id`, `transformer_id`, `ts`, `voltage_rms`, `active_power`, `cumulative_kwh`, `event_code`. PK `(meter_id, ts)`.
- `evento`: `id`, `meter_id`, `transformer_id`, `ts`, `event_code`, `origen` (TELEMETRIA, TERMINAL, CUADRILLA), `descripcion` (opcional, reportes de cuadrilla). Solo eventos distintos de NORMAL (CUC: Persistir eventos).
- `estado_red`: `entidad_tipo` (MEDIDOR, TRANSFORMADOR, CIRCUITO), `entidad_id`, `estado` (NORMAL, ALERTA, CRITICO), `ultimo_ts` (CUC: Actualizar estado).
- `permiso` y `rol_permiso`: permisos por rol (CUC: Administrar roles, usuarios y permisos).
- `asignacion_zona`: `usuario_id`, `circuito_id`, `zona` (CUC: Asignar circuitos y zonas).
- `outbox_critico` (emisor): `id`, `meter_id`, `ts`, `event_code`, `payload`, `estado` (PENDIENTE, CONFIRMADO), `intentos`, `creado_en`.
- `inbox_critico` (destino): PK `(meter_id, ts, event_code)`, `recibido_en`.
- `carga_historica`: `id`, `archivo`, `estado`, `filas_ok`, `filas_descartadas`, `inicio`, `fin` (CUC: Cargar históricos).
- `alarma`: `id`, `meter_id`, `transformer_id`, `ts`, `event_code`, `estado` (NUEVA, ATENDIDA), `atendida_por`.
- `catalogo_evento`: `codigo`, `descripcion`, `es_critico`, `activo`.
- `circuito`: `id`, `nombre`, `zona`.
- `transformador`: `id`, `nombre`, `circuito_id`, `lat`, `lon`, `zona`.
- `medidor`: `id`, `transformer_id`, `es_macro`.
- `usuario`: `id`, `nombre`, `hash_clave`, `rol` (ADMIN, OPERADOR, ANALISTA), `activo`. La zona de cada operador sale de `asignacion_zona`.
- `balance_mensual`: PK `(transformer_id, mes)`; `energia_macro`, `energia_medidores`, `perdida_kwh`, `perdida_pct`, `clase` (NORMAL, ALTO_RIESGO), `calculado_en`.
- `balance_circuito_mensual`: PK `(circuito_id, mes)`; mismas métricas agregadas por circuito.
- `hallazgo_critico`: transformadores/circuitos con fuga o hurto continuo (regla en 06).

## Requisitos
- RF-08 Índice solo en la PK de `lectura` (el HDD penaliza índices extra durante la carga).
- RF-09 Carga del listado de red (circuitos, transformadores, medidores) y de eventos de cuadrillas mediante `COPY` (CUC: Cargar listado red).
- RF-09b Carga de históricos validando cada fila (Extraer campos); las inválidas se descartan y se cuentan en `carga_historica`; admite cargar por mes.
- RNF-09 Parámetros ajustados al presupuesto de memoria de 10-despliegue.

## AC
- AC-03-1 Script `db/init.sql` crea todo desde cero sin errores.
- AC-03-2 Insertar una lectura de marzo cae en la partición de marzo.
- AC-03-3 Consulta de un transformador en un mes usa solo esa partición (`EXPLAIN`).
- AC-03-4 Cargar un mes de prueba de históricos: filas_ok + filas_descartadas = filas del archivo.
- AC-03-5 Cargar el listado de red deja circuitos, transformadores y medidores consistentes (sin huérfanos).
