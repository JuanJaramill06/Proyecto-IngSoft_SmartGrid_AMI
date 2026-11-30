# Sección 5. Diseño experimental, resultados y conclusiones

Esta sección compara experimentalmente la **Implementación Monolítica Base** (`src/monolito-base`)
con la **Arquitectura Distribuida Refinada** (`src/arquitectura-distribuida` + `src/servidor-aplicacion`)
en los dos frentes que pide la consigna: el **procesamiento de datagramas en tiempo real** y el
**análisis de datos del año simulado** (balance energético y pérdidas no técnicas). Todos los
datos en bruto están en `docs/resultados/` y se reproducen con los scripts de `scripts/metricas/`.

## 5.1 Protocolo de pruebas

### Entorno

| Elemento | Valor |
|---|---|
| Máquina | PC del laboratorio (205m05): Xeon 4 núcleos / 8 hilos, 31 GB RAM, **disco HDD**, compartido con otros equipos del curso |
| Despliegue | Docker Compose; **una implementación a la vez** en la misma máquina (D-24/D-25) |
| Monolito | 1 contenedor Spring Boot + PostgreSQL 16 (flujo síncrono, sin colas) |
| Distribuido | IceGrid (registro + nodo) con 2 `receptor-datagramas`, 2 `consumidor-datagramas`, IceStorm, `maestro-analitica` + 3 workers; `servidor-aplicacion` + nginx; PostgreSQL 16 |
| Base de datos | Misma configuración (`db/postgresql.conf`) y mismo esquema (`db/init.sql`) en las dos |
| Generador de carga | `simulador-ami` (mismo jar): 640 Smart Meters + 80 macromedidores con los IDs reales del piloto, **2 % de eventos críticos**, **semilla 42** en todas las corridas. Monolito por HTTP; distribuido por **ICE vía IceGrid** (D-26) |
| Dataset del análisis | `telemetria_ami_piloto.csv` real (47,3 GB), **marzo 2025 completo: 64.281.600 lecturas** cargadas con `scripts/cargar-historicos.sh` en las dos bases |

### Escenarios

| Id | Qué se mide | Estímulo | Driver / QAW |
|---|---|---|---|
| E1 | Latencia base y éxito en operación normal | 24 dg/s durante 180 s (la tasa real del piloto: 720 dispositivos cada 30 s) | QAW-1 (rendimiento) |
| E2 | Throughput, rechazo y pérdida ante ráfagas | Escalera de 250, 1.000 y 2.500 dg/s, 60 s cada escalón | QAW-1 / QAW-2 (escalabilidad) |
| E4 | Fiabilidad de los críticos ante falla | 24 dg/s durante 120 s; a los 30 s se detiene `consumidor-0` ~10 s | Reliable Messaging, AC-07-2 |
| E6 | Tiempo y recursos del análisis | Balance completo de marzo (80 transformadores, 4 circuitos) | QAW-2 / R7 |
| Estab. | Estabilidad sostenida | 100 dg/s durante 10 min, muestreando memoria y reinicios | Disponibilidad |

### Métricas y definiciones

- **Throughput real**: datagramas confirmados por segundo que el sistema sostuvo (no la tasa pedida).
- **Éxito**: respuesta 202 (aceptado = persistido, AC-07-1). **Pérdida**: lo que no se confirmó tras
  los 5 reintentos (sin respuesta o 503 final). Los 400/401 son rechazos de contrato, no pérdida.
- **Latencia**: del envío a la confirmación, reintentos incluidos; se reportan p50, p95 y p99.
- **E4**: críticos del outbox (`CONFIRMADO` vs pendientes) y alarmas distintas (detecta pérdidas y duplicados).
- **E6**: duración reportada por la propia ejecución del balance; CPU y RAM por contenedor cada 2 s.

### Amenaza a la validez: laboratorio compartido

El PC es compartido y el día de la medición otros equipos corrían sus propias pruebas. Cada
corrida registra la **carga del sistema** (load average a 1 min) antes y después
(`carga.txt`). La mayoría de corridas tuvo carga entre 1,7 y 7,2; **E1 del distribuido empezó con
carga 39** (otro equipo ejecutaba su análisis) y **E6 del distribuido corrió con carga media 13**
frente a 7 del monolito. Por eso: (a) las conclusiones se basan en diferencias grandes (de un
orden de magnitud), que el ruido no explica; (b) se reportan p50 y p95 como métricas principales
(robustas al ruido) y el p99 con su contexto; (c) no se ajustó ni se descartó ningún dato.

## 5.2 Resultados: procesamiento de datagramas en tiempo real

### Tabla 1. Resultados por escenario (`docs/resultados/resumen.csv`)

| Escenario | Implementación | Pedido → real (dg/s) | Enviados | Éxito | Pérdida | p50 | p95 | p99 (ms) | Carga PC |
|---|---|---|---:|---:|---:|---:|---:|---:|---|
| E1 (24 dg/s) | Monolito | 24 → 24,0 | 4.320 | 100 % | 0 % | 15 | 122 | 345 | 2,5 |
| | Distribuido | 24 → 24,0 | 4.320 | 100 % | 0 % | <1 | 1 | 2.079* | 39,0* |
| E2 (250 dg/s) | Monolito | 250 → 250,0 | 15.120 | 100 % | 0 % | 20 | 542 | 1.832 | 1,7 |
| | Distribuido | 250 → 250,1 | 15.120 | 100 % | 0 % | 223 | 1.628 | 1.922 | 4,3 |
| E2 (1.000 dg/s) | Monolito | 1.000 → **31,2** | 5.598 | 99,29 % | **0,71 %** | **6.138** | **20.269** | **37.933** | 2,9 |
| | Distribuido | 1.000 → **841,1** | 59.760 | **100 %** | **0 %** | 201 | 810 | 1.391 | 5,5 |
| E2 (2.500 dg/s) | Monolito | 2.500 → **29,5** | 5.292 | 99,28 % | **0,72 %** | **6.167** | **24.652** | **38.303** | 3,9 |
| | Distribuido | 2.500 → **1.145,4** | 149.760 | **100 %** | **0 %** | 175 | 563 | 1.174 | 5,3 |
| E4 (consumidor caído) | Distribuido | 24 → 24,0 | 2.880 | 100 % | 0 % | 1 | 1 | 69 | 2,4 |

\* Corrida con el laboratorio saturado por otro equipo (carga 39); su p99 no es representativo.

![Throughput real por escenario](../resultados/graficas/throughput.svg)

![Latencia p50 y p99 por escenario](../resultados/graficas/latencia.svg)

### Fiabilidad de los críticos (E4, Reliable Messaging)

Con `consumidor-0` detenido unos 13 s a mitad de la carga, **todos los críticos quedaron
`CONFIRMADO` en el outbox (4.674) y generaron exactamente 4.674 alarmas distintas**: 0 perdidos y
0 duplicados (AC-07-2, AC-13-6). Mientras el consumidor estaba caído, el `EmisorConfiable` los
reintentó y el replica-group de IceGrid los entregó a la otra réplica; la inbox evitó duplicados.

### Estabilidad sostenida

100 dg/s durante 10 min con 2 % de críticos, misma carga en las dos implementaciones:

| | Monolito | Distribuido |
|---|---|---|
| Throughput sostenido | **70,5 dg/s** (no sostiene los 100 pedidos) | **100 dg/s** (59.761 lecturas persistidas de ~60.000) |
| Envíos fallidos | **18** de 50.568 | **0** |
| Críticos | — | 5.888 CONFIRMADOS = 5.888 alarmas distintas |
| Reinicios / errores en logs | 0 / 0 | 0 / 0 |
| Memoria | app 190 → 224 MB, estable | `icegrid` 687 → 804 MB, estable (límite 5 GB) |

En ráfagas cortas (E2 a 250 dg/s durante 60 s) el monolito sí respondía; sostenido durante 10
minutos, la cola de peticiones síncronas crece y empieza a fallar ya a 100 dg/s. Ninguna de las dos
implementaciones se cayó, y ambas se recuperan solas de un reinicio sin perder datos (política
`unless-stopped` y volúmenes persistentes; probado reiniciando los contenedores: 1.626 alarmas
antes y después).

## 5.3 Resultados: análisis del año simulado (balance energético)

### Tabla 2. E6, balance completo de marzo 2025 (64.281.600 lecturas)

| | Monolito (secuencial) | Distribuido (maestro + 3 workers) |
|---|---:|---:|
| Duración del balance | **126 s** | **339 s** |
| Transformadores / circuitos calculados | 80 / 4 | 80 / 4 |
| Transformadores sin datos | 0 | 0 |
| Memoria pico de la JVM | 73 MB | 48 MB |
| CPU máx. PostgreSQL / aplicación | 43 % / 24 % | 80 % / 13 % (icegrid) |
| Carga media del PC durante la corrida | 7,1 | 13,0 |
| Coincidencia con la referencia del dataset | 80/80 misma clase | **idéntico al monolito** (0,000000 pp) |

![Tiempo del balance mensual](../resultados/graficas/balance-tiempo.svg)

### Resultados del balance energético (marzo 2025)

![Pérdida por transformador en marzo](../resultados/graficas/balance-marzo.svg)

| Circuito | Energía inyectada (macro, kWh) | Energía facturada (medidores, kWh) | Pérdida (kWh) | Pérdida (%) | Clase |
|---|---:|---:|---:|---:|---|
| MT-01 Norte | 516.994,4 | 494.797,7 | 22.196,7 | 4,29 | NORMAL |
| MT-02 Sur | 522.073,1 | 504.573,4 | 17.499,7 | 3,35 | NORMAL |
| MT-03 Oeste | 494.937,4 | 478.769,6 | 16.167,9 | 3,27 | NORMAL |
| MT-04 Oriente | 499.945,2 | 479.326,6 | 20.618,7 | 4,12 | NORMAL |
| **Total piloto** | **2.033.950,1** | **1.957.467,2** | **76.482,9** | **3,76** | |

**Transformadores críticos detectados en marzo (pérdida > 10 %, ALTO RIESGO):**

| Transformador | Circuito | Inyectada (kWh) | Facturada (kWh) | Pérdida | Evidencia de campo |
|---|---|---:|---:|---:|---|
| **T-102** | MT-01 | 26.139,5 | 20.335,6 | **22,20 %** | REP-2025-0322: "sospecha derivación clandestina / bypass" (20-mar) |
| **T-412** | MT-04 | 24.036,9 | 19.431,4 | **19,16 %** | REP-2025-0211: "gran acometida industrial intervenida" (18-feb, en seguimiento) |

Los otros 78 transformadores quedan entre **3,0 % y 3,7 %** (pérdidas técnicas operativas). El
umbral del 10 % separa sin ambigüedad las dos poblaciones: en todo el año de referencia, el máximo
NORMAL es 3,64 % y el mínimo ALTO RIESGO es 16,71 %.

**Validación.** El balance calculado coincide con `balance_mensual_referencia.csv` entregado por
los profesores en los **80 transformadores**: misma clase en todos, diferencias máximas de 0,43 kWh
en la energía y **0,006 puntos** en el porcentaje (redondeo). Monolito y distribuido producen
resultados idénticos entre sí. En la referencia anual, los transformadores con fraude continuo a lo
largo del año son T-102, T-115, T-205, T-308 y T-412 (42 meses-transformador en ALTO RIESGO), que
coinciden con los reportes de las cuadrillas (`eventos_cuadrillas.csv`).

> Alcance: por tiempo de carga en el HDD compartido (~55-98 min por mes y por base), el experimento
> E6 se ejecutó sobre **un mes completo** (marzo, 64,3 M lecturas) en las dos implementaciones. El
> mismo comando cubre el año (`bash scripts/cargar-historicos.sh <destino>` sin mes).

## 5.4 Análisis y conclusiones técnicas

1. **En tiempo real, la arquitectura distribuida cumple los drivers donde el monolito falla.**
   Con carga normal (E1, 250 dg/s) las dos cumplen. Ante ráfagas, el monolito colapsa: sostiene
   **~30 dg/s** (frente a 1.000-2.500 pedidos), su p99 pasa de **38 s** y pierde el **0,7 %** de los
   datagramas; incluso sostenido a 100 dg/s durante 10 min se queda en 70 dg/s y falla envíos. El
   distribuido sostiene **841-1.145 dg/s (≈30-40× más)** con **0 % de pérdida** y p99 de ~1,2-1,4 s. La causa es estructural: el monolito valida, persiste y actualiza el estado
   **dentro de la misma petición** (sin cola), así que cada petición lenta bloquea a las demás; en
   el distribuido el receptor confirma tras validar (Thread Pool acotado + AMD) y la persistencia
   ocurre asíncronamente (IceStorm + Producer-Consumer en lotes).

2. **El trade-off del desacoplamiento es visible y medible.** Con carga baja, el p50 del monolito
   (15-20 ms) es menor que el del distribuido en ráfaga moderada (~200 ms): pasar por IceGrid,
   IceStorm y la serialización ICE cuesta latencia. Es el trade-off "desacoplamiento vs sobrecarga
   de serialización" de la sección 2: se paga latencia en el caso fácil para ganar throughput y
   ausencia de pérdidas en el caso difícil, que es el que importa para el COD.

3. **Reliable Messaging cumple su objetivo.** Con un consumidor caído (E4) y en 10 minutos de carga
   sostenida, **ningún crítico se perdió ni se duplicó** (4.674 y 5.888 críticos, todos confirmados).
   Esto valida el driver de entrega garantizada de Last Gasp / fraude sobre redes inestables.

4. **El throughput del distribuido tiene un techo de ~1.100 dg/s en una sola máquina.** No alcanzó
   los 2.500 dg/s del QAW-2: todas las réplicas comparten 8 hilos y un HDD con PostgreSQL. La
   arquitectura escala horizontalmente (más receptores/consumidores en el replica-group de IceGrid,
   más nodos), pero en este experimento todo corre en un solo nodo; superar el techo requiere
   repartir las réplicas en varias máquinas y la base en un almacenamiento más rápido o particionado
   por circuito.

5. **En el análisis mensual el monolito fue más rápido (126 s vs 339 s), y el diseño lo explica.**
   El balance está dominado por **leer 64 M filas del disco**. En la implementación actual el
   maestro hace **una sola consulta** de extremos por mes y solo reparte a los workers la resta/suma
   final (D-27): el Master-Worker paraleliza aritmética barata y agrega coordinación, mientras el
   cuello de botella (I/O de PostgreSQL al 80 %) sigue siendo secuencial. Además, el distribuido
   corrió con casi el doble de carga ajena en el PC. Ambos calculan exactamente lo mismo.
   **Mejora propuesta:** que cada worker consulte su propio subconjunto (por transformador o por
   partición `lectura_2025_MM`), para que la lectura del disco sí se reparta (Separable Dependencies);
   con varias máquinas y la base particionada, el tiempo se dividiría entre los workers.

6. **Corrección del análisis.** El balance identifica automáticamente los transformadores con
   hurto continuo (T-102 y T-412 en marzo; T-102, T-115, T-205, T-308 y T-412 en el año de
   referencia), con resultados idénticos a la referencia y coherentes con los reportes de las
   cuadrillas en campo, que es el objetivo de negocio del piloto (R7).

**Conclusión general.** La arquitectura distribuida refinada con Broker (IceGrid), Asynchronous
Queuing (IceStorm), Reliable Messaging (outbox/inbox), Thread Pool y Producer-Consumer resuelve
los drivers de **rendimiento ante ráfagas, fiabilidad de los críticos y disponibilidad** que el
monolito no puede cumplir (de 30× a 40× más throughput y 0 pérdidas frente a 0,7 %), a costa de
mayor latencia en carga baja y complejidad de despliegue. Para el **análisis histórico**, el
Master-Worker tal como está implementado no aporta mejora porque no reparte el acceso a datos; es
la principal línea de mejora identificada por la validación experimental.
