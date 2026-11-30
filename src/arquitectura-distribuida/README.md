# arquitectura-distribuida

Implementacion de la arquitectura distribuida refinada (patrones de 13-patrones-implementacion.md:
Protection Proxy, Reliable Messaging con Outbox/Inbox, Broker/IceGrid, Observer, Master-Worker
con Separable Dependencies). Usa ZeroC ICE (IceGrid, IceStorm) como middleware, en vez de un
broker de mensajes externo, por decision explicita del equipo (docs/decisiones.md D-20/D-21).
Operacion y despliegue en `despliegue/distribuido/README.md`.

## Paquete `com.icesi.smartgrid.distribuido.ingesta` — `receptor-datagramas`

Primer salto (dispositivo -> receptor) por ICE (D-26). `Ingesta` es la interfaz Slice
(`enviarDatagrama`/`enviarEvento`); `ServicioIngestaReal` es el `Original` (valida con
`nucleo.Validador`, persiste con `BuferLecturas`-equivalente, enriquece con la topologia en
memoria). Dos Proxy en cadena, cada uno un participante del patron Protection Proxy (13 §1):

- `ProxyProteccionIngesta` + `ClavesDispositivo` (ahora en `nucleo.dominio`, compartida con el
  monolito, RF-13): exige la clave de dispositivo por tipo (spec 08) antes de delegar.
- `PoolValidacion` (`limitador-tasa` del diagrama de despliegue): `ThreadPoolExecutor` con cola
  acotada y rechazo 503 bajo rafaga (AC-13-7), para que un pico de datagramas no tumbe el proceso.
- `EmisorConfiable` + `RepositorioOutbox`: Reliable Messaging (13 §6, D-18) para los criticos —
  Outbox antes de enviar, reintento periodico, Exactly-Once en efecto hacia el consumidor.
- `EntregaIceStorm`/`EntregaReceptor`/`Entrega`: el critico sale por IceStorm (Asynchronous
  Queuing) hacia `consumidor-datagramas`.
- `CargadorRed`: recarga topologia y catalogo (RF-01b/RF-33) sin reiniciar el proceso.
- `ServidorReceptor`: arranque IceGrid, registro como `receptor-datagramas` en un `replica-group`
  (Broker, D-21).

## Paquete `com.icesi.smartgrid.distribuido.consumidor` — `consumidor-datagramas`

Suscrito al topic de IceStorm (`ConsumidorCriticosIce`, Observer del lado del critico).
`ExtractorDatagrama` + `ControlIdempotencia` (Inbox del Reliable Messaging) deduplican;
`BuferLecturas` consolida en lotes (RF-06) antes de `PersistenciaConsumidor` (lecturas, eventos,
estado de la red, alarmas); `DeadLetterPostgres` guarda lo que no se pudo persistir tras agotar
reintentos (13 §5, no depende de que algo este escuchando un topico en ese instante).
`ServidorConsumidor` registra el proceso en IceGrid, replicado (2 instancias, D-21).

## Paquete `com.icesi.smartgrid.distribuido.maestro` — `maestro-analitica` / `worker-balance`

Master-Worker + Separable Dependencies (RF-28, 13 §9):

- `Tarea`: unidad autocontenida por (transformador, mes).
- `MaestroAnalitica.crearTareas`: agrupa los extremos del mes (`nucleo.RepositorioLecturas`) en
  una `Tarea` por transformador.
- `ColaTrabajos` (interfaz) / `ColaTrabajosEnMemoria` (implementacion): `getTask()`/
  `confirmarTarea()`, con reasignacion si un worker no confirma a tiempo (RF-29) — es el
  `cola-trabajos-balance` del diagrama de despliegue. `ServicioAnaliticaIce` la expone por ICE
  a los `WorkerBalance` remotos (ya no solo en memoria del mismo proceso).
- `WorkerBalance`: bucle pedir-procesar-confirmar, usa `CalculadorBalance` de `nucleo`.
- `MaestroAnalitica.ejecutarMes`/`ejecutarAnio`: orquesta N workers contra la cola compartida,
  consolida por circuito (`consolidador-circuitos`) y calcula los hallazgos de fuga/hurto
  continuo (D-13, racha >= 3 meses en `ALTO_RIESGO`).
- `MaestroAnalitica.persistir`: `escritor-resultados`, guarda en `RepositorioBalance` de `nucleo`.

## Pruebas

`MaestroAnaliticaIntegracionTest` corre contra un PostgreSQL embebido y compara el resultado
distribuido (3 workers) con el recorrido secuencial sobre los mismos datos: cierra
AC-06-2/AC-13-9 ("el resultado con 3 workers coincide al 100% con el secuencial") y detecta el
hallazgo D-13 esperado. `MaestroAnaliticaOrquestacionTest`/`ColaTrabajosEnMemoriaTest` cubren
AC-07-3 (un worker que toma una tarea y nunca la confirma: otro worker la termina sin perdida ni
duplicado). `ReceptorIngestaTest`/`IceGridReceptorTest` cubren el Proxy de proteccion y el pool
de validacion; `ConsumidorNucleoTest`/`ConsumidorIceTest` cubren la idempotencia y el dead-letter.
