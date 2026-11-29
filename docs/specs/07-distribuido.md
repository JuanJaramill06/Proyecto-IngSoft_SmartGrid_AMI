# 07 – Arquitectura distribuida refinada

> **Actualizado por D-20/D-21:** el middleware interno ya no es RabbitMQ, es **ZeroC ICE**.
> IceGrid hace de Broker (registro y localización); IceStorm hace de Asynchronous Queuing
> (temas pub/sub); Reliable Messaging se mantiene igual (Outbox/Inbox en PostgreSQL) y se
> transporta sobre invocaciones ICE *twoway* con reintento.

## Componentes
**simulador-ami** llama directo, por IceGrid (Broker), a **receptor-datagramas** (×2 réplicas en `replica-group` round-robin; valida, publica en IceStorm, responde 202) → **tópicos IceStorm** → **consumidor-datagramas** (×2; persiste, detecta críticos) → **servidor-aplicacion** (API/SSE/UI, detrás de **nginx**). **maestro-analitica** (registrado en IceGrid) + **worker-balance** (×3, localizan al maestro vía IceGrid) para el balance anual.

nginx (D-22) balancea solo el tráfico HTTP/SSE de los operadores hacia `servidor-aplicacion` (dashboard web): ICE es un protocolo binario propio, no HTTP, así que nginx no se interpone en la ingesta; el reparto entre las 2 réplicas de `receptor-datagramas` lo hace el `replica-group` de IceGrid (round-robin), igual que lo describe D-22.

## Estilos arquitectónicos (macro)
- **Orientado a objetos distribuidos (Broker/ORB)**: ICE/IceGrid da transparencia de localización entre receptor, consumidor, maestro y workers.
- **Orientado a eventos / publicación-suscripción** sobre IceStorm: desacopla ingesta, persistencia y notificación.
- **Cliente-servidor en capas** (presentación, aplicación, dominio, datos) para la aplicación web.
- **Pipeline/Master-Worker** para el análisis histórico.
Cada uno se justifica en la ficha del informe (12).

## Patrones y driver (detalle de implementación en 13)
| Patrón | Dónde | Driver |
|---|---|---|
| Proxy (Protection) | `servidor-aplicacion` (filtro de rol/zona por endpoint) detrás de nginx; bloqueo de cuenta tras 5 intentos | Seguridad (QAW-3) |
| **Broker (ICE/IceGrid)** | `registerServer`/`locateServer` para receptor↔consumidor y servidor-aplicacion↔maestro-analitica↔worker-balance | Interoperabilidad/Modificabilidad (QAW-4) — **implementado**, ya no descartado (D-21) |
| Asynchronous Queuing | receptor → tópicos IceStorm `topic.lecturas` / `topic.criticos` (+ tema de dead-letter) | Rendimiento y escalabilidad (QAW-1) |
| Reliable Messaging | Outbox/Inbox + confirmaciones en críticos, transportado sobre ICE twoway | Fiabilidad de alarmas (QAW-2) |
| Observer | alarmas → sesiones SSE por zona | Latencia de notificación (QAW-3) |
| MVC | servidor-aplicacion | Modificabilidad |
| Thread Pool | consumidor y receptor (adaptadores ICE + pool propio de persistencia) | Rendimiento |
| Producer-Consumer | búfer acotado en el consumidor | Eficiencia y contrapresión |
| Master-Worker + Separable Dependencies | maestro-analitica + 3 workers, localizados vía Broker (ICE) | Tiempo del análisis anual |

QAW-4 se cubre ahora con el contrato JSON/HTTP (API externa), MVC, la lista de eventos administrable **y** el propio Broker de ICE (interoperabilidad/reubicación de servidores sin romper clientes).

Topología ICE: `IceGrid Registry` (1 nodo) como Broker; tópico IceStorm `topic.lecturas` (equivalente a las antiguas colas AMQP; los críticos van por `enviarCritico` twoway, no por un tópico, y la dead-letter es la tabla `lectura_descartada`, no un tópico). Cada componente expone un *adapter* ICE (`ReceptorAdapter`, `ConsumidorAdapter`, `MaestroAdapter`) registrado en IceGrid con su `object identity` propia.

## Requisitos
- RF-25 Receptor responde 202 sin esperar persistencia; 503 si el tópico/búfer supera el límite.
- RF-26 Críticos van por `topic.criticos` con entrega confirmada (ICE twoway + Outbox/Inbox) y reintento.
- RF-27 Consumidor idempotente por `(meter_id, timestamp)`.
- RF-28 Maestro crea una tarea autocontenida por (transformador, mes) (13 §9); workers (SPMD, MIMD), localizados vía Broker ICE, calculan y devuelven resultados; el maestro consolida.
- RF-28b La notificación de alarma llega solo a los operadores cuya `asignacion_zona` incluye el circuito de la alarma (CUC: Notificar la alarma).
- RF-29 Si un worker falla, la tarea sin confirmar se reasigna (el maestro detecta vía *timeout* de ICE o caída de sesión con IceGrid).
- RF-30 `broker-registro` (IceGrid) — pasa de P2 a **P0 implementado** (D-20/D-21), según 13 §4.
- RF-30b Dead-letter obligatorio para `topic.lecturas`: tabla `lectura_descartada` en PostgreSQL (no un tema IceStorm, que descarta lo publicado en un tema sin suscriptor).

## AC
- AC-07-1 Bajo la ráfaga QAW-1 y sin fallos inducidos, aceptados (202) = persistidos.
- AC-07-2 Matar el consumidor 10 s y reiniciarlo: 0 críticos perdidos ni duplicados; las pérdidas de normales se reportan aparte (política At-Most-Once de NORMAL, ver 13 §6).
- AC-07-3 Matar un worker durante el análisis: el resultado final sigue completo e idéntico.
- AC-07-4 Notificación a 30 suscriptores SSE con p95 dentro del objetivo de 09.
- AC-07-5 (nuevo) Reubicar el `maestro-analitica` a otro nodo/puerto y actualizar solo su registro en IceGrid: los workers y el servidor-aplicacion lo siguen localizando sin cambios de código (demuestra transparencia de localización del Broker).
