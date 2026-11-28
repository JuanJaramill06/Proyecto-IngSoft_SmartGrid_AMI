# servidor-aplicacion

Propiedad conjunta (docs/specs/14-reparto.md, 08-aplicacion.md). RF-13: misma API que
`monolito-base`. Este modulo trae por ahora solo la parte de **A**: `/salud`, balance
(ejecutar/consultar resultados) y las dos cargas (listado de red e historicos). Sesion,
ingesta, alarmas, SSE, catalogo de eventos y el resto de endpoints P0/P1 (B, 08-aplicacion.md)
se agregan en paquetes hermanos cuando el los construya — `ConfiguracionPersistencia` ya deja
comentado donde van sus beans.

## Paquetes

- `red` — `ContextoRed`: la topologia en memoria (RF-01b), igual patron que el `ContextoRed`
  del monolito. Se carga al arrancar y se recarga tras `POST /api/admin/carga/listado-red`.
- `balance` — `ServicioBalanceDistribuido` + `BalanceController`: mismo `Solicitud`/`Ejecucion`
  JSON que el monolito, pero cada mes se reparte con `MaestroAnalitica.ejecutarAnio`
  (maestro-analitica + worker-balance de `arquitectura-distribuida`) en vez del recorrido
  secuencial de un solo hilo (RF-22). El CPU medido es el del hilo que orquesta, no la suma de
  los workers — una aproximacion conocida; la duracion si es exacta y compara limpio entre
  1/2/3 workers (E6, `smartgrid.balance.workers`).
- `carga` — las dos cargas de spec 08 (RF-09/RF-09b), que no existian en ningun lado:
  - `ServicioCargaListadoRed`: corre `db/cargas/listado_red.sql` con `psql` (el COPY corre
    dentro del contenedor de Postgres, spec 03) y despues llama a `ContextoRed.recargar()`.
    Necesita el cliente `psql` disponible donde corra este servicio.
  - `ServicioCargaHistoricos`: lee el CSV de lecturas linea por linea en un hilo de fondo,
    descarta las filas invalidas contandolas (RF-09b) e inserta el resto con
    `RepositorioLecturas.insertarLote`. Queda en `carga_historica`
    (`RepositorioCargaHistorica`, en `nucleo`) para la bitacora.
- `salud` — `/salud` (RNF-03): 200/503 segun la conexion a la base y si la topologia esta
  cargada.

## Pruebas

- `SaludControllerTest`, `BalanceControllerTest`, `CargaControllerTest`: `@WebMvcTest` con
  dobles de Mockito.
- `ServicioBalanceDistribuidoTest`, `ServicioCargaHistoricosTest`, `ServicioCargaListadoRedTest`:
  la maquina de estados en aislamiento (candado de una ejecucion/carga a la vez, que una
  topologia sin cargar o un archivo inexistente dejan FALLIDA) sin levantar Spring ni Postgres.
- `BalanceAnualDistribuidoTest`: `@SpringBootTest` contra PostgreSQL embebido
  (`BaseDatosEmbebida`, mismo patron que el del monolito) con los mismos datos y umbrales que
  `BalanceAnualTest` del monolito — mismo JSON, mismos resultados (AC-06-2, AC-06-3).

## Pendiente (de B, o conjunto)

- Sesion (RF-31/RF-31b), ingesta `/api/datagramas` y `/api/eventos`, alarmas + SSE + atender,
  catalogo de eventos, mapa y estado en tiempo real, CRUD de usuarios/roles/permisos y
  asignacion de zonas (P1).
- Hoy ningun endpoint valida rol (401/403, AC-08-1): depende de que exista sesion.
