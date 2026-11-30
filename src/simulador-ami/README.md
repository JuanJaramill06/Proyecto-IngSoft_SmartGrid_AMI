# Simulador AMI (spec 05)

Generador de carga concurrente (*Edge AMI Simulator*, RF-15 a RF-19d): simula múltiples **Smart
Meters**, **Macromedidores de transformador** y **Terminales portátiles de campo** emitiendo
datagramas de telemetría con la estructura del contrato R12 (`meter_id`, `transformer_id`,
`timestamp`, `voltage_rms`, `active_power`, `cumulative_kwh`, `event_code`) y disparando eventos
críticos de prueba (caída de tensión, sobrecarga, `LAST_GASP`, manipulación/fraude) hacia
**cualquiera de las dos implementaciones** (monolito o distribuido): ambas exponen la misma API
HTTP de ingesta (RF-13), así que el simulador no sabe ni le importa contra cuál corre.

Envía por HTTP con reintento y backoff exponencial (RF-18/RF-19d, Reliable Messaging del lado del
dispositivo): un 400 es un rechazo definitivo del contrato y no se reintenta; un 503 (saturado) o
una falla de red sí.

## Compilar

Desde la raíz del repositorio:

```bash
mvn -pl src/simulador-ami -am clean verify     # compila nucleo + simulador y corre las pruebas
```

El jar ejecutable queda en `src/simulador-ami/target/simulador-ami-1.0.0-ejecutable.jar`.

## Ejecutar

```bash
java -jar src/simulador-ami/target/simulador-ami-1.0.0-ejecutable.jar \
    --destino http://127.0.0.1:18081 \
    --modo CONTINUO --tasa 24 --duracion 60 \
    --medidores 10 --macros 1 --terminales 0 --pct-criticos 0.02
```

Todos los parámetros se pasan como `--nombre valor` (RF-19c); ninguno es obligatorio salvo
`--destino`, que apunta al monolito (`http://127.0.0.1:18081` por defecto en el laboratorio,
spec 10) o al distribuido por ICE (`ice:SmartGridIceGrid/Locator:...`, ver más abajo), según cuál
se esté probando.

| Parámetro | Por defecto | Para qué |
|---|---|---|
| `--destino` | `http://localhost:8080` | **Obligatorio en la práctica.** Base URL de la API HTTP (monolito o distribuido). |
| `--modo` | `CONTINUO` | `CONTINUO` (tasa sostenida) o `RAFAGA` (QAW-1: fija la tasa en 2.500 dg/s, solo varía `--duracion`). |
| `--tasa` | `24` (`2500` en modo ráfaga) | Datagramas por segundo a emitir. |
| `--duracion` | `60` | Segundos que dura la corrida. |
| `--pct-criticos` | `0` | Fracción `[0,1]` de datagramas que salen como evento crítico en vez de `NORMAL`. |
| `--medidores` | `10` | Cuántos Smart Meters (`SM-xxxx`) simular. |
| `--macros` | `1` | Cuántos macromedidores (`MACRO-T-xxx`) simular. |
| `--terminales` | `0` | Cuántas terminales de campo (`TERM-xxx`) simular (reportan eventos, no telemetría continua). |
| `--red-inestable` | `0` | Fracción `[0,1]` de envíos que fallan de entrada (para medir reintentos/Missing Rate). |
| `--semilla` | `42` | Semilla aleatoria, para corridas reproducibles. |
| `--concurrencia` | `256` | Envíos HTTP simultáneos del `Despachador`. |
| `--dataset` | *(ninguno)* | Ruta a un CSV del dataset histórico: si se da, reproduce esas filas en orden y a su instante fijo en vez de generar sintéticamente (RF-17). |
| `--id-corrida` | hora actual (ms) | Sufijo del archivo de métricas. |

## Clave de dispositivo (spec 08)

Si el destino es el **monolito**, `ProxyProteccionIngesta` exige una clave de dispositivo por tipo
(RNF-02, sin valor por defecto: sin la clave del tipo que se esté simulando, el monolito responde
401). El simulador la toma de las mismas variables de entorno que usa el propio monolito/distribuido:

```bash
export SMARTGRID_CLAVE_MEDIDORES=... SMARTGRID_CLAVE_MACROS=... SMARTGRID_CLAVE_TERMINALES=...
java -jar src/simulador-ami/target/simulador-ami-1.0.0-ejecutable.jar --destino http://127.0.0.1:18081 ...
```

Si el destino es el **distribuido**, el primer salto es **ICE vía IceGrid** (D-26), con las mismas
claves y `--destino "ice:SmartGridIceGrid/Locator:tcp -h <host> -p <puerto>"`. IceGrid devuelve
los receptores con direcciones de la red de Docker, así que el simulador tiene que correr dentro de
esa red; `scripts/distribuido/simular.sh` lo hace (mismas flags, sin `--destino`):

```bash
bash scripts/distribuido/simular.sh --tasa 24 --duracion 60 --medidores 640 --macros 80 --pct-criticos 0.02
```

## Métricas

Cada corrida escribe `metricas/envios-<id-corrida>.csv` (una fila por datagrama: instante,
`meter_id`, código HTTP, latencia, intentos) y al terminar imprime un resumen (tasa real
alcanzada, Success Rate, latencia). Es la fuente de las gráficas de AC-05-1 y de la validación
experimental comparativa (spec 09): se corre la misma línea de comandos contra el monolito y
contra el distribuido y se comparan los dos CSV.

## Reproducir el dataset anual (RF-17)

Para medir contra el histórico de un año completo en vez de tráfico sintético, se usa
`--dataset <ruta-al-csv>` apuntando a un extracto del dataset entregado por los profesores
(mismas columnas del contrato R12). La carga del listado de red (circuitos/transformadores/
medidores) y de los históricos a la base de datos se hace aparte, por los scripts
`scripts/monolito/cargar-red.sh` / `scripts/distribuido/cargar-red.sh` y
`POST /api/admin/carga/historicos` — el simulador solo reproduce telemetría en tiempo real, no
carga el histórico a la base.
