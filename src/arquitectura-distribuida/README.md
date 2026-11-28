# arquitectura-distribuida

Propiedad conjunta (docs/specs/14-reparto.md). Este modulo trae por ahora solo la parte de
**A**: `maestro-analitica` y `worker-balance` (Master-Worker + Separable Dependencies,
docs/specs/13-patrones-implementacion.md §9). El receptor, el consumidor y los adapters
ICE/IceGrid (B, 07-distribuido.md) se agregan en paquetes hermanos cuando el los construya.

## Paquete `com.icesi.smartgrid.distribuido.maestro`

- `Tarea`: tarea autocontenida por (transformador, mes) — RF-28, "Separable Dependencies".
- `MaestroAnalitica.crearTareas`: agrupa los extremos del mes (de `nucleo`'s
  `RepositorioLecturas`, ya construido por B) en una `Tarea` por transformador.
- `ColaDeTareas`: el `getTask()`/`confirmarTarea()` en memoria — el mismo contrato que tendra
  el adapter ICE de `maestro-analitica` cuando exista, sin la capa de red todavia (ver el pom).
  Reasigna una tarea si su worker no la confirma a tiempo (RF-29).
- `WorkerBalance`: `processTask` (usa el `CalculadorBalance` de `nucleo`) y el bucle
  pedir-procesar-confirmar.
- `MaestroAnalitica.ejecutarMes`/`ejecutarConCola`: lanza N workers concurrentes contra una
  cola compartida y consolida por circuito (`consolidador-circuitos`).
- `MaestroAnalitica.ejecutarAnio`: corre varios meses y calcula los hallazgos de fuga/hurto
  continuo (D-13, racha de >= 3 meses consecutivos en `ALTO_RIESGO`).
- `MaestroAnalitica.persistir`: `escritor-resultados`, guarda todo en el `RepositorioBalance`
  de `nucleo`.
- `MaestroAnalitica.limitarATransformadores`: recorte para el modo demo en vivo (RF-24b).

## Pruebas

`MaestroAnaliticaIntegracionTest` corre contra un PostgreSQL embebido y compara el resultado
distribuido (3 workers) con el recorrido secuencial sobre los mismos datos: cierra
AC-06-2/AC-13-9 ("el resultado con 3 workers coincide al 100% con el secuencial") y detecta el
hallazgo D-13 esperado. `MaestroAnaliticaOrquestacionTest` cubre AC-07-3 simulando un worker
que toma una tarea y nunca la confirma (se cae): otro worker la termina sin perdida ni
duplicado.

## Pendiente (de B, o conjunto)

- Adapters ICE/IceGrid para `receptor-datagramas`, `consumidor-datagramas` y el registro de
  `maestro-analitica`/`worker-balance` como servidores IceGrid (RF-30, AC-07-5): hoy
  `ColaDeTareas` cumple el mismo contrato lógico en memoria.
- `servidor-aplicacion` consultando `maestro-analitica` vía IceGrid en vez de in-process.
