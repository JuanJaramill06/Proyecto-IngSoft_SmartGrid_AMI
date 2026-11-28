# 13 – Implementación de cada patrón (según el material del profesor)

Fuente: Sesión 26 (Observer, MVC, Proxy), Sesión 27 (Broker, Asynchronous Queuing, Reliable Messaging) y Sesión 28 (Thread Pool, Master-Worker, Separable Dependencies, Fork/Join, Producer-Consumer). Cada patrón se implementa con los **participantes canónicos de la diapositiva** y esos nombres aparecen en el código (clase o paquete `patrones/<patron>`), para poder señalarlos en la sustentación. Cada sección es también la base de la ficha (a)-(d) del informe (12 §3).

## 1. Proxy (S26) – driver de seguridad
- **Variante:** Protection Proxy (valida permisos antes de delegar) y, a nivel de infraestructura, reverse proxy (nginx).
- **Participantes:** `AbstractOriginal` = interfaz `ServicioIngesta` (y `ServicioBalance`); `RealSubject` = `ServicioIngestaReal`; `Proxy` = `ProxyProteccionIngesta`.
- **Secuencia:** cliente → `service()` en el proxy → pre-procesamiento (token/clave del dispositivo, rol, permiso en `rol_permiso`) → delega al real → post-procesamiento (auditoría) → respuesta.
- **Dónde:** receptor (dispositivos) y servidor-aplicacion (usuarios). nginx: terminación y filtro en el borde.
- **Trade-off:** sobrecarga de indirección y de verificación en cada llamada; se mide en E1 con y sin proxy.
- **AC:** AC-13-1 petición sin credencial → 401 y el `RealSubject` no se ejecuta (prueba con contador).

## 2. Observer (S26) – driver de notificación a operadores
- **Participantes:** `ISub` (attach, detach, notifyObservers) y `Subject` = `AlarmaSujeto`; `IObs` (update) y `Observer` = `SesionOperadorSSE`.
- **Secuencia:** el operador abre el SSE → `attach`; llega una alarma (mensaje del exchange `smartgrid.notificaciones`) → `notifyObservers()` → `update()` en cada sesión de la zona; al cerrar o expirar → `detach`.
- **Decisiones:** modelo *push* con carga mínima (id, circuito, evento, hora); el detalle se consulta por la API (pull). Evitar *lapsed listeners*: `detach` al cerrar la conexión, al error de escritura y por tiempo de inactividad.
- **Trade-off:** orden de entrega no garantizado entre observadores y riesgo de fugas; se mide en E5 (30 operadores).
- **AC:** AC-13-2 tras cerrar 10 sesiones, `observers.size()` baja en 10 y no queda memoria retenida.

## 3. MVC (S26) – modificabilidad
- **Participantes:** `Model` = servicios de dominio y `ModeloEstadoRed` (es un `Subject` de Observer); `View` = páginas/paneles (mapa, panel por zona); `Controller` = controladores REST/Web.
- **Regla del curso:** *Fat Model, Skinny Controller*: los controladores solo validan la entrada y delegan; el modelo no importa librerías de UI.
- **Variante:** MVC web (vista pasiva sobre HTTP) con actualización de vistas por SSE (Observer).
- **Trade-off:** complejidad inicial y riesgo de *Fat Controller*.
- **AC:** AC-13-3 ningún controlador contiene reglas de negocio (revisión de código) y el modelo compila sin dependencias de UI.

## 4. Broker (S27, POSA 1) – evaluado y no implementado (P2)
- **Definición del curso:** intermediario central con transparencia de localización (`registerServer`, `locateServer`); participantes Client, Client-Side Proxy, Broker, Server-Side Proxy, Server y Bridge; variantes directa/indirecta y latidos. Favorece modificabilidad e interoperabilidad.
- **Disparadores del material:** IP o puerto que cambian y rompen clientes, sistemas políglotas, servidores que se reubican o replican en caliente.
- **Por qué no aplica aquí:** todo el sistema es Java sobre HTTP/JSON en una sola máquina; Docker Compose ya resuelve servicios por nombre (el material cuenta Kube-DNS como forma de Broker arquitectónico); los workers piden tareas a la cola (pull), así que nadie necesita localizarlos. Un registro propio sumaría un componente sin resolver un problema real.
- **Cómo se cubre QAW-4:** interoperabilidad con el contrato R12 en JSON/HTTP (cualquier dispositivo, cualquier lenguaje); modificabilidad con la lista de eventos administrable, MVC y la librería `nucleo`.
- **RabbitMQ no es el Broker del curso:** implementa Asynchronous Queuing y mensajería fiable (§5, §6). No se rotula como Broker.
- **Plan de reserva (solo si el profesor lo exige):** `broker-registro` mínimo (directorio en memoria, latido a 5 s, expira a 15 s) con `ProxyClienteAnalitica` / `ProxyServidorAnalitica`; el servidor-aplicacion localiza al maestro. Unas 2 h.
- **Se documenta en el informe** como patrón evaluado y descartado, con estos motivos.

## 5. Asynchronous Queuing (S27, Erl) – rendimiento y escalabilidad
- **Participantes:** `IMessageProducer` (enqueue) con `ServiceConsumer` = receptor; `MessageQueue` = `cola.lecturas` y `cola.criticos` (FIFO, acotadas, durables); `IMessageConsumer` (dequeue/ack) con `ServiceProvider` = consumidor-datagramas (workers).
- **Secuencia:** encolamiento rápido → confirmación inmediata y el receptor libera hilos → el mensaje espera en la cola → el consumidor extrae a su ritmo y confirma → respuesta opcional con *Correlation ID* (resultados del análisis).
- **Decisiones:** entrega *pull* (`prefetch` limitado); cola acotada (`x-max-length`, rechazo al desbordar → el receptor responde 503); **Dead Letter Queue** `cola.lecturas.dlq` para mensajes que fallan repetidamente; nivelación de picos hacia PostgreSQL.
- **Trade-off:** consistencia eventual y gestión de DLQ.
- **AC:** AC-13-5 en E2 la profundidad de cola sube durante la ráfaga y vuelve a 0 después; un mensaje con datos corruptos termina en la DLQ sin frenar al resto.

## 6. Reliable Messaging (S27, Erl/EIP) – fiabilidad de alarmas
- **Participantes:** `ReliableMessagingSource` (RMS) = `EmisorFiable` en el receptor; `ReliableMessagingDestination` (RMD) = `DestinatarioFiable` en el consumidor; `PersistentStore` = tablas `outbox_critico` (emisor) e `inbox_critico` (destino); `DeliveryAssuranceEngine` = `PoliticaEntrega`.
- **Política por tipo de evento (compromiso medido):**
  - NORMAL: *At-Most-Once* por fallo del emisor (publica sin Outbox; confirma asíncrono). Barato y rápido.
  - CRÍTICO (Last Gasp, tamper, overload): *Exactly-Once* en efecto = At-Least-Once + deduplicación.
- **Secuencia (crítico):** 1) guardar en `outbox_critico` antes de publicar; 2) publicar con *publisher confirm*; 3) el destino verifica `inbox_critico` por `(meter_id, ts, event_code)`: si es nuevo lo registra y procesa, si no lo ignora; 4) *ack* manual y el emisor purga el Outbox; 5) si falta la confirmación, un reintento periódico reenvía los pendientes.
- **Primer salto (dispositivo → receptor):** el simulador/terminal reintenta con *backoff* hasta recibir 202 en eventos críticos; el receptor deduplica por la misma clave, sin cambiar el contrato R12.
- **Trade-off:** sobrecarga de I/O en disco y deduplicación; se mide comparando latencia de críticos vs normales (E3) y la pérdida con fallo inducido (E4/E8).
- **AC:** AC-13-6 con el consumidor caído 10 s: 0 críticos perdidos y 0 duplicados en `alarma`; los normales se reportan aparte (puede haber pérdida, es el compromiso elegido).

## 7. Thread Pool (S28)
- **Participantes:** `Executor` (execute), `ThreadPool`, `Runnable`, `Worker`.
- **Dónde:** consumidor-datagramas (hilos de escritura por lotes) y receptor (hilos de validación). Pool fijo, cola FIFO acotada y política de rechazo que provoca contrapresión (503).
- **Parámetros:** hilos = núcleos asignados (p. ej. 4 en el consumidor), cola de 1.000 tareas.
- **Monolito:** usa el pool por defecto del servidor web, sin ajuste (control experimental).
- **AC:** AC-13-7 con 8.000 peticiones simultáneas el número de hilos del proceso se mantiene constante.

## 8. Producer-Consumer (S28)
- **Participantes:** `Producer` = oyentes de RabbitMQ; `Queue` = `ArrayBlockingQueue` acotada en el consumidor; `Consumer` = escritores a PostgreSQL que agrupan hasta 500 filas.
- **Mecanismo:** suspensión pasiva (cola llena: el productor espera; vacía: el consumidor duerme); contrapresión hacia RabbitMQ vía `prefetch`.
- **AC:** AC-13-8 CPU del consumidor en reposo < 5 % (sin espera activa) y sin `OutOfMemoryError` en E2.

## 9. Master-Worker + Separable Dependencies (S28) – análisis anual
- **Participantes:** `Master` = `maestro-analitica` (createTasks, getTask, addPartialResult, processPartialResult) con cola de tareas (`cola.trabajos-balance`) y cola de resultados (`cola.resultados-balance`); `Worker` = `worker-balance` (requestTask, processTask), **pull** con `prefetch = 1` para balanceo automático; `Task` con `createTask(Data)`.
- **Separable Dependencies:** el Master ejecuta `separateDependencies()`: crea una tarea autocontenida por (transformador, mes) con la lista de medidores y el macro (copia de solo lectura, sin locks). La dependencia cruzada —la consolidación por circuito, que necesita varios transformadores— se saca de los workers y la hace el Master al final (*reduce*).
- **Secuencia:** preparar tareas → lanzar workers → bucle (pedir tarea, procesar, devolver parcial) → consolidar por circuito y año → apagar.
- **Tolerancia a fallos:** tarea sin *ack* se reencola; resultado idéntico al del monolito.
- **Trade-off:** costo de partir y coordinar (Amdahl) y I/O del disco compartido; se mide en E6 con 1, 2 y 3 workers.
- **AC:** AC-13-9 el resultado con 3 workers coincide al 100 % con el secuencial y el tiempo se reporta por número de workers.

## 10. Fork/Join (S28) – no se usa
Es para cómputo recursivo divide-y-vencerás; el análisis es plano (por transformador y mes), así que corresponde Master-Worker. Se justifica en el informe como patrón evaluado y descartado.

## Qué decir en la sustentación (una frase por patrón)
Cada integrante debe poder decir: driver atacado, participantes → clases, una prueba que lo demuestre y el trade-off medido.
