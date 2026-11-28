# 13 – Implementación de cada patrón (según el material del profesor)

Fuente: Sesión 26 (Observer, MVC, Proxy), Sesión 27 (Broker, Asynchronous Queuing, Reliable Messaging) y Sesión 28 (Thread Pool, Master-Worker, Separable Dependencies, Fork/Join, Producer-Consumer). Las diapositivas son la **guía**, no una plantilla a copiar literal: lo que debe calzar es la **estructura** que usa el profesor para presentar cada patrón (driver/problema → fuerzas en conflicto → participantes canónicos → secuencia → consecuencias/trade-offs), igual a la ficha (a)-(d) que pide 12 §3. Cada sección de abajo sigue esa estructura en el mismo orden: **(a) Driver/QAW** (el título de la sección), **(b) Fuerzas en conflicto**, **(c) Participantes** (con su mapeo a los componentes reales del Deployment.pdf), **(d) Trade-off/consecuencias**. Los nombres de clase usan el término canónico de la diapositiva cuando el profesor lo define (p. ej. `Original`, no `RealSubject`); cuando el Deployment.pdf ya nombra ese mismo rol con un nombre propio (p. ej. `emisor-confiable`), se usa ese nombre en el código, citando entre paréntesis el término canónico para la sustentación.

## 1. Proxy (S26) – driver de seguridad (QAW-3)
- **Variante:** Protection Proxy (valida permisos antes de delegar). nginx (D-22) es un ejemplo de **Remote Proxy** (intermediario de red, slide 20 S26: "Reverse Proxies (Nginx)"), no del Protection Proxy que sí implementamos en código; solo hace de reverse proxy HTTP/SSE delante de `servidor-aplicacion` para el dashboard web y no protege la ingesta (ICE no es HTTP).
- **Fuerzas en conflicto:** controlar el acceso (seguridad, bloqueo de cuenta, zona del operador) sin que el cliente note el control, vs. la sobrecarga de una indirección y una verificación en cada llamada.
- **Participantes (slide 19, S26):** `AbstractOriginal` = interfaz `ServicioIngesta` (y `ServicioBalance`); `Original` = `ServicioIngestaReal`; `Proxy` = `ProxyProteccionIngesta` (en `receptor-datagramas`, clave de dispositivo) y `ProxyProteccionApi` (en `servidor-aplicacion`, sesión + rol + zona); `Client` = quien invoca (dispositivo o usuario).
- **Secuencia:** `Client` → `service()` en el `Proxy` → pre-procesamiento (token/clave del dispositivo, rol, permiso en `rol_permiso`, pertenencia del circuito a la `asignacion_zona` del usuario) → delega en `Original` → post-procesamiento (auditoría: usuario/IP/resultado) → respuesta.
- **QAW-3 (acceso indebido al mapa):** el proxy de `servidor-aplicacion` cuenta los intentos fallidos de login por usuario; al quinto consecutivo bloquea la cuenta y emite una alerta al ADMIN (<1 min); un `GET /api/circuitos/{id}` o `POST /api/eventos` fuera de la zona asignada se rechaza (403) antes de llegar a `Original`, así que nunca puede forzar un estado falso en el mapa.
- **Dónde:** `receptor-datagramas` (dispositivos, clave por tipo) y `servidor-aplicacion` (usuarios, rol + zona), detrás de nginx solo para el segundo.
- **Trade-off:** sobrecarga de indirección y de verificación en cada llamada; se mide en E1 con y sin proxy, y el costo del bloqueo de cuenta se mide en E9 (disponibilidad del operador legítimo vs protección).
- **AC:** AC-13-1 petición sin credencial → 401 y `Original` no se ejecuta (prueba con contador); AC-13-1b (QAW-3) 5 intentos fallidos consecutivos bloquean la cuenta y generan la alerta; una petición fuera de zona nunca cambia `estado_red`.

## 2. Observer (S26) – driver de notificación a operadores
- **Fuerzas en conflicto:** bajo acoplamiento entre el estado de la red y quién lo consume (el `Subject` no conoce a sus observadores concretos) vs. orden de entrega no garantizado entre observadores y riesgo de *lapsed listeners* si no se hace `detach` a tiempo.
- **Participantes:** `ISub` (attach, detach, notifyObservers) y `Subject` = `modelo-estado-red`/`gestion-eventos` (del `aplicacion-dashboard.jar`); `IObs` (update) y `Observer` = `tiempo-real` (sesión SSE por operador, mismo `.jar`).
- **Secuencia:** el operador abre el SSE → `attach`; llega una alarma (mensaje publicado en el tópico IceStorm `topic.criticos`, o una lectura normal en `topic.lecturas` que cambia el estado) → `notifyObservers()` → `update()` en cada sesión cuya `asignacion_zona` incluye el circuito; al cerrar o expirar → `detach`.
- **Decisiones:** modelo *push* con carga mínima (id, circuito, evento, hora); el detalle se consulta por la API (pull). Evitar *lapsed listeners*: `detach` al cerrar la conexión, al error de escritura y por tiempo de inactividad.
- **Trade-off:** orden de entrega no garantizado entre observadores y riesgo de fugas; se mide en E2/E5 (QAW-1, hora pico con 500 `LAST_GASP` en 1 min y 30 operadores conectados): 99 % de las alarmas deben verse en <5 s y el mapa cargar en <2 s pese al volumen de notificaciones.
- **AC:** AC-13-2 tras cerrar 10 sesiones, `observers.size()` baja en 10 y no queda memoria retenida.

## 3. MVC (S26) – modificabilidad
- **Fuerzas en conflicto:** separar presentación, control y dominio para poder cambiar la vista (mapa, panel) sin tocar las reglas de negocio, vs. la complejidad inicial y el riesgo de un *Fat Controller* si la separación no se respeta.
- **Participantes:** `Model` = servicios de dominio y `modelo-estado-red` (del `aplicacion-dashboard.jar`; es un `Subject` de Observer); `View` = `vista-dashboard` (mapa, panel por zona); `Controller` = `controlador-dashboard` (controladores REST/Web).
- **Secuencia (slide 14, S26):** `View` → evento del usuario → `Controller.service()` → valida entrada y delega en `Model` → `Model` cambia estado y notifica (Observer) → `View` se actualiza.
- **Regla del curso:** *Fat Model, Skinny Controller*: los controladores solo validan la entrada y delegan; el modelo no importa librerías de UI.
- **Variante:** MVC web (vista pasiva sobre HTTP) con actualización de vistas por SSE (Observer).
- **Trade-off:** complejidad inicial y riesgo de *Fat Controller*.
- **AC:** AC-13-3 ningún controlador contiene reglas de negocio (revisión de código) y el modelo compila sin dependencias de UI.

## 4. Broker (S27, POSA 1) – implementado con ZeroC ICE (D-20/D-21)
- **Fuerzas en conflicto:** transparencia de localización e interoperabilidad (el cliente no sabe ni le importa dónde vive el servidor) vs. el Broker como punto único de localización (y de falla) y la latencia extra de resolver la primera invocación.
- **Definición del curso:** intermediario central con transparencia de localización (`registerServer`, `locateServer`); participantes Client, Client-Side Proxy, Broker, Server-Side Proxy, Server y Bridge; variantes directa/indirecta y latidos. Favorece modificabilidad e interoperabilidad.
- **Decisión vigente (D-20/D-21):** por instrucción explícita del equipo se usa **ICE para todo** el middleware distribuido. Esto revierte la decisión original (D-12) de descartarlo: el disparador ya no es "no hace falta" sino un requisito dado; se documenta igual el análisis tecnico porque sigue siendo valido como justificacion de *trade-offs*, no como motivo para no implementarlo.
- **Participantes → ICE:**
  - `Client` = cualquier componente que invoca (receptor, servidor-aplicacion, workers).
  - `Client-Side Proxy` = el *stub* generado por el compilador Slice de ICE a partir de la interfaz `.ice` (p. ej. `ServicioAnalitica`, `ServicioIngesta`).
  - `Broker` = **IceGrid Registry** (1 nodo): mantiene el directorio de *object adapters* activos (`registerServer`/`locateServer` ≈ IceGrid `IceGrid::Registry` + `IceGrid::Query`).
  - `Server-Side Proxy` = el *Ice Object Adapter* de cada servicio (`ReceptorAdapter`, `ConsumidorAdapter`, `MaestroAdapter`, `WorkerAdapter`).
  - `Server` = la clase que implementa el *servant* (`ServicioIngestaReal`, `MaestroAnaliticaImpl`, `WorkerBalanceImpl`).
  - `Bridge` = no se necesita (todo el sistema es Java; sin heterogeneidad de protocolos que interconectar).
- **Secuencia:** 1) cada servicio arranca y registra su *adapter* en IceGrid con una *object identity* fija (p. ej. `maestro-analitica@MaestroAdapter`); 2) IceGrid vigila con latidos (*node/server liveness*) y expira el registro si el proceso cae; 3) un cliente obtiene un proxy indirecto (`maestro-analitica@MaestroAdapter`) y lo invoca sin conocer IP/puerto; 4) IceGrid resuelve la ubicación actual y enruta la invocación; 5) si el servidor se reubica (otro host/puerto), el cliente no cambia una sola línea: solo IceGrid se entera.
- **Dónde:** receptor↔consumidor (ingesta) y servidor-aplicacion↔maestro-analitica↔worker-balance (analítica) — alcance ampliado a "todo" por instrucción explícita, no solo al analítico como contemplaba el plan de reserva original.
- **Trade-off:** sobrecarga de un componente adicional (IceGrid Registry) como punto único de localización (mitigado en el informe discutiendo réplica de IceGrid, fuera de alcance de esta entrega); latencia extra de resolución en la primera invocación (IceGrid cachea después).
- **AC:** AC-13-4 (nuevo) reubicar `maestro-analitica` a otro puerto y que los workers/servidor-aplicacion lo sigan localizando sin cambios de código ni redeploy de los clientes (ver AC-07-5).

## 5. Asynchronous Queuing (S27, Erl) – rendimiento y escalabilidad, sobre IceStorm
- **Fuerzas en conflicto:** desacoplar al productor del ritmo del consumidor para absorber ráfagas (QAW-1/QAW-2) sin bloquear al emisor, vs. que IceStorm no retiene en disco lo no entregado (a diferencia de las colas durables de RabbitMQ), así que lo no persistido en tránsito se puede perder si el tópico cae.
- **Participantes (slide 12, S27):** `IMessageProducer` (enqueue) y su implementación `ServiceConsumer` = `publicador-confiable` en `receptor-datagramas`; `MessageQueue` = **tópicos IceStorm** `topic.lecturas` y `topic.criticos` (pub/sub con cola interna por suscriptor); `IMessageConsumer` (dequeue/ack) y su implementación `ServiceProvider` = `consumidor-datagramas` (el hilo suscriptor dentro del `.jar`, antes de repartir a `extractor-datagrama`).
- **Secuencia:** publicación rápida al tópico → el publicador no espera a los suscriptores y libera hilos → IceStorm entrega a cada suscriptor a su propio ritmo (cola interna por suscriptor) → el suscriptor procesa y, si se requiere, confirma vía invocación ICE de vuelta.
- **Decisiones:** suscripción `oneway` para lecturas normales (máximo throughput, sin esperar confirmación) y `twoway` para críticos (ver Reliable Messaging); cola interna del suscriptor acotada (`QoS` de IceStorm: `reliability=ordered`, límite de cola configurado); **tema de dead-letter** `topic.lecturas.dlq` para mensajes que el suscriptor rechaza repetidamente (publicados manualmente desde el `catch` del suscriptor); nivelación de picos hacia PostgreSQL igual que antes.
- **Trade-off:** IceStorm no ofrece por defecto la persistencia en disco que traía RabbitMQ (colas durables de fábrica); si el proceso de IceStorm cae, los mensajes en tránsito no persistidos se pierden. Se compensa con Reliable Messaging (Outbox/Inbox, §6) para los críticos, que no dependen de que el tópico los retenga.
- **AC:** AC-13-5 en E2 la profundidad de la cola interna del suscriptor sube durante la ráfaga y vuelve a 0 después; un mensaje con datos corruptos termina en el tema `topic.lecturas.dlq` sin frenar al resto.

## 6. Reliable Messaging (S27, Erl/EIP) – fiabilidad de alarmas, sobre invocaciones ICE
- **Fuerzas en conflicto:** garantizar que ningún crítico (Last Gasp, tamper, overload) se pierda (QAW-1, confiabilidad de alarmas) vs. la sobrecarga de persistir antes de enviar, deduplicar en destino y esperar una invocación síncrona en vez de publicar y olvidar.
- **Participantes (slide 16, S27):** `ReliableMessagingSource` (RMS) = `emisor-confiable` en `receptor-datagramas` (coincide con el nombre del Deployment.pdf); `ReliableMessagingDestination` (RMD) = `control-idempotencia` en `consumidor-datagramas` (también literal del diagrama); `PersistentStore` = tablas `outbox_critico` (emisor) e `inbox_critico` (destino); `DeliveryAssuranceEngine` = `PoliticaEntrega`.
- **Qué cambia con ICE:** el patrón es el mismo (persistencia previa + confirmación + deduplicación); lo único que cambia es el transporte: en vez de *publisher confirm* de RabbitMQ se usa una invocación ICE **twoway** (`enviarCritico(...)` devuelve o lanza excepción de forma síncrona), y el reintento ante fallo lo maneja `emisor-confiable` interceptando las excepciones de ICE (`Ice.ConnectionRefusedException`, `Ice.TimeoutException`) con el mismo *backoff* que antes.
- **Política por tipo de evento (compromiso medido):**
  - NORMAL: *At-Most-Once* por fallo del emisor (se publica por IceStorm sin pasar por Outbox). Barato y rápido.
  - CRÍTICO (Last Gasp, tamper, overload): *Exactly-Once* en efecto = At-Least-Once + deduplicación.
- **Secuencia (crítico):** 1) guardar en `outbox_critico` antes de invocar; 2) invocar `enviarCritico(...)` **twoway** sobre el proxy ICE del consumidor (localizado vía Broker, §4); 3) `control-idempotencia` verifica `inbox_critico` por `(meter_id, ts, event_code)`: si es nuevo lo registra y procesa, si no lo ignora y responde éxito igual (idempotente); 4) la invocación retorna sin excepción y `emisor-confiable` purga el Outbox; 5) si la invocación lanza excepción o hace *timeout*, un reintento periódico reenvía los pendientes del Outbox.
- **Primer salto (dispositivo → receptor):** sigue siendo HTTP/JSON (el contrato R12 no cambia); el simulador/terminal reintenta con *backoff* hasta recibir 202 en eventos críticos; el receptor deduplica por la misma clave antes de pasarlo a ICE.
- **Trade-off:** sobrecarga de I/O en disco y deduplicación, más la latencia propia de una invocación síncrona ICE (vs. publicar y olvidar); se mide comparando latencia de críticos vs normales (E3) y la pérdida con fallo inducido (E4/E8).
- **AC:** AC-13-6 con el consumidor caído 10 s: 0 críticos perdidos y 0 duplicados en `alarma`; los normales se reportan aparte (puede haber pérdida, es el compromiso elegido).

## 7. Thread Pool (S28)
- **Fuerzas en conflicto:** acotar los hilos/recursos del proceso para no agotar memoria/CPU bajo ráfaga (QAW-1/QAW-2) vs. sostener throughput: una cola acotada demasiado chica rechaza (503) antes de tiempo, demasiado grande acumula latencia.
- **Participantes (slide 7, S28):** `Executor` (execute), `ThreadPool`, `Runnable`, `Worker`.
- **Dónde:** `escritor-lotes` en `consumidor-datagramas` (hilos de escritura por lotes) y `validador-datagramas` en `receptor-datagramas` (hilos de validación, junto a `limitador-tasa`). Pool fijo, cola FIFO acotada y política de rechazo que provoca contrapresión (503).
- **Parámetros:** hilos = núcleos asignados (p. ej. 4 en el consumidor), cola de 1.000 tareas.
- **Monolito:** usa el pool por defecto del servidor web, sin ajuste (control experimental).
- **Nota:** `limitador-tasa` (del Deployment.pdf, dentro de `receptor-datagramas.jar`) no corresponde a ningún patrón de las sesiones 26-28 (no hay Rate Limiter en el temario del curso); se documenta aquí como mecanismo adicional, no catalogado, que complementa al Thread Pool para la contrapresión del QAW-1.
- **AC:** AC-13-7 con 8.000 peticiones simultáneas el número de hilos del proceso se mantiene constante.

## 8. Producer-Consumer (S28)
- **Fuerzas en conflicto:** desacoplar el ritmo de llegada (IceStorm) del ritmo de escritura a PostgreSQL mediante suspensión pasiva (CPU en reposo), vs. el acoplamiento temporal que igual queda por la cola acotada: si el consumidor no alcanza, la cola se llena y hay que ejercer contrapresión hacia IceStorm.
- **Participantes (slide 7 §5, S28):** `Producer` = suscriptor IceStorm, implementado como `extractor-datagrama` (callback `onMensaje` del tópico `topic.lecturas`/`topic.criticos` dentro de `consumidor-datagramas`); `Queue` = `ArrayBlockingQueue` acotada en el consumidor; `Consumer` = `escritor-lotes` (escribe a PostgreSQL agrupando hasta 500 filas, vía `consolidador-lecturas`/`actualizador-estado`/`detector-alarmas`).
- **Mecanismo:** suspensión pasiva (cola llena: el productor espera; vacía: el consumidor duerme); contrapresión hacia IceStorm bajando la tasa de `ack` del suscriptor (equivalente al `prefetch` de antes).
- **AC:** AC-13-8 CPU del consumidor en reposo < 5 % (sin espera activa) y sin `OutOfMemoryError` en E2.

## 9. Master-Worker + Separable Dependencies (S28) – análisis anual
- **Fuerzas en conflicto:** paralelizar el balance anual entre varios workers para bajar el tiempo (QAW-2, crecimiento del parque) vs. el costo de partir el trabajo, coordinar y consolidar (ley de Amdahl) y la contención del disco compartido con el dataset.
- **Participantes (slides 10 y 16, S28):** `Master` = `maestro-analitica` (createTasks, getTask, addPartialResult, processPartialResult), registrado en IceGrid (Broker, §4); el `.jar` incluye además `cargador-listado-red` y `lector-historico` (cargan topología/dataset antes de `createTasks`) y `consolidador-circuitos`/`escritor-resultados` (hacen el *reduce* en `addPartialResult`/`processPartialResult`); `Worker` = `worker-balance` (requestTask, processTask), con `calculador-balance`/`clasificador-perdidas` como la lógica de `processTask`; **localiza al Master vía IceGrid** y le pide tarea por invocación ICE (`getTask()`) en vez de hacer *pull* de una cola AMQP — el balanceo automático ahora lo da que cada worker solo pide la siguiente tarea cuando termina la anterior (mismo efecto que `prefetch = 1`); `Task` con `createTask(Data)`.
- **Tópicos de respaldo:** `topic.trabajos-balance` / `topic.resultados-balance` (IceStorm) quedan como mecanismo alterno de notificación de progreso/consolidación, no como el canal principal de asignación de tarea (ese es la invocación directa al Master vía Broker).
- **Separable Dependencies:** el Master ejecuta `separateDependencies()`: crea una tarea autocontenida por (transformador, mes) con la lista de medidores y el macro (copia de solo lectura, sin locks). La dependencia cruzada —la consolidación por circuito, que necesita varios transformadores— se saca de los workers y la hace `consolidador-circuitos` en el Master al final (*reduce*), que `escritor-resultados` persiste.
- **Secuencia:** preparar tareas → lanzar workers → bucle (pedir tarea, procesar, devolver parcial) → consolidar por circuito y año → apagar.
- **Tolerancia a fallos:** tarea sin *ack* se reencola; resultado idéntico al del monolito.
- **Trade-off:** costo de partir y coordinar (Amdahl) y I/O del disco compartido; se mide en E6 con 1, 2 y 3 workers.
- **AC:** AC-13-9 el resultado con 3 workers coincide al 100 % con el secuencial y el tiempo se reporta por número de workers.

## 10. Fork/Join (S28) – no se usa
- **Fuerzas en conflicto (por qué no aplica):** Fork/Join resuelve cómputo recursivo divide-y-vencerás, donde cada subtarea puede a su vez partirse (la fuerza que lo justificaría no está presente aquí); el balance anual es un recorrido plano por (transformador, mes) sin recursión, así que la fuerza real —repartir trabajo independiente entre varios procesos— ya la resuelve Master-Worker sin la sobrecarga de `fork`/`join` recursivo.
Se justifica en el informe como patrón evaluado y descartado.

## Qué decir en la sustentación (una frase por patrón)
Cada integrante debe poder decir: driver atacado, participantes → clases, una prueba que lo demuestre y el trade-off medido.
