# Monolito base (spec 04)

Arquitectura de referencia del proyecto Smart Grid AMI: **un solo proceso Spring Boot** con flujo **síncrono**. Recibe el datagrama, lo valida, lo guarda, genera la alarma si es crítico y recién entonces responde. No tiene broker, colas ni hilos propios (RNF-10).

Es deliberadamente simple porque es la **línea base** con la que se compara la arquitectura distribuida (spec 07). La lógica de dominio y el acceso a datos vienen de `src/nucleo`, la misma librería que usa el distribuido (D-05). Así, la diferencia medida es de arquitectura y no de código.

## Compilar y probar

Desde la raíz del repositorio:

```bash
mvn -pl src/monolito-base -am clean verify     # compila nucleo + monolito y corre las pruebas
```

Las pruebas no necesitan Docker ni una base instalada. Levantan un **PostgreSQL 16 embebido** con el `db/init.sql` real y usan una topología pequeña de prueba.

El jar ejecutable queda en `src/monolito-base/target/monolito-base.jar`.

## Ejecutar

> **En el PC del laboratorio se usa Docker Compose:** ver [despliegue/monolito/README.md](../../despliegue/monolito/README.md)
> (`arrancar.sh`, `cargar-red.sh`, `humo.sh`). Lo de abajo sirve para correr el jar a mano.

Toda la configuración entra por variables de entorno (RNF-02). La clave de la base **no tiene valor por defecto**.

| Variable | Por defecto | Para qué |
|---|---|---|
| `SMARTGRID_DB_HOST` | `localhost` | Host de PostgreSQL. En Compose es el nombre del servicio; nunca va fijo en el código (D-24/D-25). |
| `SMARTGRID_DB_PORT` | `5432` | Puerto de PostgreSQL. |
| `SMARTGRID_DB_NAME` | `smartgrid` | Base de datos. |
| `SMARTGRID_DB_USER` | `smartgrid` | Usuario. |
| `SMARTGRID_DB_PASSWORD` | *(vacía)* | Clave. Se pasa siempre por el entorno. |
| `SMARTGRID_DB_POOL` | `10` | Conexiones del pool. |
| `SMARTGRID_ANIO_BALANCE` | `2025` | Año del balance anual (spec 06). |
| `PUERTO` | `8080` | Puerto HTTP dentro del contenedor. Compose lo publica en `127.0.0.1:18081` (spec 10). |
| `LOG_FORMATO` | `logstash` | Logs en JSON a stdout (RNF-04). Vacío = texto, útil en desarrollo. |

```bash
export SMARTGRID_DB_HOST=localhost SMARTGRID_DB_PORT=15433 SMARTGRID_DB_PASSWORD=...
java -jar src/monolito-base/target/monolito-base.jar
```

Notas de arranque:
- **La JVM corre en UTC.** `MonolitoApplication` la fija al arrancar, porque el driver JDBC impone la zona de la JVM a cada sesión (RNF-05, ver `db/postgresql.conf`).
- **Si la base no responde, el servicio arranca igual** y `/salud` responde **503**. Cada consulta a `/salud` reintenta cargar la topología y el catálogo; el healthcheck de Compose espera hasta que responda 200 (RF-39).
- **Antes de recibir datagramas hay que cargar el listado de red** con `db/cargas/listado_red.sql`. Si no, todos los transformadores son "inexistentes" (RF-01).

## API

Toda la API usa **snake_case**, igual que el contrato del datagrama (spec 01). Los errores tienen siempre la forma `{"estado": 400, "motivos": [...]}`.

| Método y ruta | Qué hace | Respuestas |
|---|---|---|
| `GET /salud` | Indica si el servicio está listo (RNF-03). | 200 listo · 503 sin base o sin red cargada |
| `POST /api/datagramas` | CUC *Transmitir telemetría* / *Registrar evento*. | 202 · 400 con motivos · 503 |
| `POST /api/eventos` | Evento de una terminal de campo o de una cuadrilla, sin medición. | 202 · 400 · 503 |
| `GET /api/alarmas?estado=NUEVA&circuitos=MT-01,MT-02&limite=100` | CUC *Consultar alarmas*. | 200 |
| `PATCH /api/alarmas/{id}` | CUC *Atender alarma*. | 200 · 404 · 409 si ya la atendió otro operador |
| `GET /api/alarmas/stream?circuitos=MT-02` | Alarmas en tiempo real por **SSE** (CUC *Notificar la alarma*). | `text/event-stream` |
| `POST /api/balance/ejecutar` | CUC *Estimar balance y pérdidas*; corre en segundo plano. | 202 · 409 si ya hay una ejecución en curso |
| `GET /api/balance/ejecucion` | Estado y costo de la última ejecución (tiempo, CPU, RAM). | 200 · 404 si nunca se ejecutó |
| `GET /api/balance/resultados?clase=ALTO_RIESGO` | Resultados por transformador y circuito, y hallazgos. | 200 · 400 si la clase no existe |
| `GET /operacion.html` | Consola de operación: inicio de sesión, zonas asignadas, mapa y alarmas en vivo (AC-04-1, CU-01); `/consola.html` redirige aquí. | página HTML |

Mientras no entre la seguridad (tarea *aplicación P0*: login, roles y Proxy), el operador escribe su nombre al atender y elige sus circuitos con `?circuitos=`. Después, el nombre saldrá de su sesión y los circuitos de su `asignacion_zona`.

### Ejemplos

```bash
M=http://localhost:18081

# Lectura normal: 202 y queda guardada antes de responder (RF-10).
curl -s -X POST $M/api/datagramas -H 'Content-Type: application/json' -d '{
  "meter_id":"SM-0001","transformer_id":"T-101","timestamp":"2025-01-01T00:00:30",
  "voltage_rms":119.6,"active_power":0.863,"cumulative_kwh":4411.13,"event_code":"NORMAL"}'
# {"nuevo":true,"critico":false,"alarma_id":null}

# Crítico: genera evento, estado CRITICO y alarma, y la avisa por SSE.
curl -s -X POST $M/api/datagramas -H 'Content-Type: application/json' -d '{
  "meter_id":"SM-0002","transformer_id":"T-101","timestamp":"2025-01-14T09:30:00Z",
  "voltage_rms":0,"active_power":0,"cumulative_kwh":4500.2,"event_code":"LAST_GASP"}'
# {"nuevo":true,"critico":true,"alarma_id":1}

# Inválido: 400 con todos los motivos y nada guardado (RF-01).
curl -s -X POST $M/api/datagramas -H 'Content-Type: application/json' -d '{
  "meter_id":"SM-0001","transformer_id":"T-999","timestamp":"2025-01-01T00:00:00Z",
  "voltage_rms":500,"active_power":0.8,"cumulative_kwh":1,"event_code":"INVENTADO"}'

# Reporte de cuadrilla.
curl -s -X POST $M/api/eventos -H 'Content-Type: application/json' -d '{
  "meter_id":"SM-0002","transformer_id":"T-101","timestamp":"2025-06-02 08:45:00",
  "event_code":"TAMPER_ALARM","origen":"CUADRILLA","descripcion":"sello roto / bornera manipulada"}'

# Escuchar alarmas de MT-01 en vivo (dejar abierto en otra terminal).
curl -N "$M/api/alarmas/stream?circuitos=MT-01"

# Atender.
curl -s -X PATCH $M/api/alarmas/1 -H 'Content-Type: application/json' -d '{"atendida_por":"operador1"}'

# Balance: año completo, o modo demo (RF-24b) con un mes y un transformador.
curl -s -X POST $M/api/balance/ejecutar
curl -s -X POST $M/api/balance/ejecutar -H 'Content-Type: application/json' \
     -d '{"meses":[1],"transformadores":["T-101"]}'
curl -s $M/api/balance/ejecucion        # duracion_ms, cpu_ms, memoria_pico_mb
curl -s "$M/api/balance/resultados?clase=ALTO_RIESGO"
```

La consola se abre en `http://localhost:18081/operacion.html`. En el PC del laboratorio, el puerto está ligado a `127.0.0.1`, así que hay que abrir un túnel: `ssh -L 18081:localhost:18081 swarch@10.147.20.65`.

## Cómo está organizado (MVC)

Los **controladores** solo traducen HTTP y delegan ("Skinny Controller"). Las reglas viven en los **servicios del modelo** ("Fat Model", spec 13 §3).

| Paquete | Clases | Rol |
|---|---|---|
| `ingesta` | `IngestaController` → `ServicioIngesta` | Flujo síncrono: extraer campos → `Validador` → combinar circuito y zona → **una transacción** con lectura, evento, estado de la red y alarma → 202. Después de confirmar, publica `AlarmaRegistradaEvento`. |
| `alarmas` | `AlarmasController` → `ServicioAlarmas`; `ISub`, `AlarmaSujeto`, `IObs`, `SesionOperadorSSE` | Consultar y atender alarmas, y notificarlas por SSE con el **patrón Observer**. |
| `balance` | `BalanceController` → `ServicioBalance` | Balance anual en **un solo hilo**, mes por mes, con el `CalculadorBalance` de nucleo; hallazgos D-13; medición de costo. |
| `red` | `ContextoRed` | Topología, catálogo y `Validador` en memoria (RF-01b); se recargan sin reiniciar (RF-33). |
| `salud` | `SaludController` | `/salud` real: la base responde y la red está cargada. |
| `configuracion` | `ConfiguracionPersistencia` | Conecta los repositorios de `nucleo/persistencia`, que no usan Spring, con el `DataSource`. |
| `web` | `ManejadorErrores`, `SolicitudInvalidaException` | Traduce los errores a los códigos de RF-04. |

### Observer (spec 13 §2, Sesión 26)

| Participante del curso | En el código |
|---|---|
| `ISub` (attach, detach, notifyObservers) | `alarmas/ISub.java` |
| `Subject` | `alarmas/AlarmaSujeto.java`: recibe `AlarmaRegistradaEvento` y avisa **solo a los interesados en ese circuito** |
| `IObs` (update) | `alarmas/IObs.java` |
| `Observer` | `alarmas/SesionOperadorSSE.java`: la conexión SSE de un operador |

- **Lapsed listeners:** una sesión se quita sola al cerrarse, al expirar (30 min; el navegador reconecta) o al fallar una escritura.
- **Apagado:** al apagar el servicio, `AlarmaSujeto` cierra todas las sesiones *antes* del apagado "graceful" del servidor web. Si no, `docker compose stop` esperaría 30 s.
- **Trade-off que se mide en E5:** en el monolito el aviso sale en el mismo hilo de la petición de ingesta, así que con muchos operadores conectados la ingesta los espera.

### Decisiones que conviene conocer

- **Fechas:** un timestamp sin zona (`2025-01-01T00:00:30`, o con espacio como en el dataset) se toma como **UTC**.
- **Idempotencia:** si la lectura `(meter_id, timestamp)` ya existía, el datagrama no se vuelve a procesar: no hay otro evento, otra alarma ni otro aviso (RF-02, AC-13-6).
- **Estado de la red:** el medidor refleja su último datagrama. El transformador y el circuito **solo suben** con un evento (ALERTA si no es crítico, CRITICO si lo es), así que una lectura NORMAL de un medidor no borra la alarma de otro.
- **Origen del evento:** un `TERM-xxx` queda como `TERMINAL`. Por `/api/eventos` solo se aceptan `TERMINAL` y `CUADRILLA`.
- **Balance:** por cada mes, **una consulta** a la partición trae el mínimo y el máximo de cada medidor, que es todo lo que necesita "energía = máx − mín" (D-07). Un transformador sin macromedidor ese mes se cuenta como "sin datos". El **modo demo** (`meses`/`transformadores`) no toca los hallazgos del año completo.

## Trazabilidad

| Requisito / AC | Dónde | Prueba |
|---|---|---|
| RF-10 flujo síncrono en la misma petición | `ServicioIngesta` | `IngestaSincronaTest` |
| RF-11 alarmas por SSE en el mismo proceso | `AlarmaSujeto`, `AlarmasController` | `NotificacionSseTest`, `AlarmaSujetoTest` |
| RF-12 balance en un solo hilo | `ServicioBalance` | `BalanceAnualTest`, `HallazgosTest` |
| RF-13 reutiliza nucleo | `ConfiguracionPersistencia`, `ContextoRed` | `ArranqueMonolitoTest` |
| RF-01 / RF-01b / RF-02 / RF-04 | `ServicioIngesta`, `ManejadorErrores` | `IngestaSincronaTest` |
| RF-33 catálogo sin reiniciar | `ContextoRed.recargarCatalogo` | `ArranqueMonolitoTest` |
| AC-04-1 normal y crítico de punta a punta, alarma visible | ingesta + SSE + `operacion.html` | `IngestaSincronaTest`, `NotificacionSseTest`, `AlarmasApiTest` |
| AC-04-3 balance medido en tiempo, CPU y RAM | `ServicioBalance.Ejecucion` | `BalanceAnualTest` |
| AC-13-2 sin lapsed listeners | `AlarmaSujeto`, `SesionOperadorSSE` | `AlarmaSujetoTest` |
| RNF-03 `/salud` | `SaludController` | `SaludControllerTest`, `ArranqueMonolitoTest` |

AC-04-2, que pide documentar los rechazos y las latencias bajo ráfaga, se cubre con las corridas de la spec 09 en el PC del laboratorio. No es una prueba unitaria.
