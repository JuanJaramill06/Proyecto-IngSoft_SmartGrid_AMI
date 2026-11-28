# 07 – Arquitectura distribuida refinada

## Componentes
nginx (entrada) → **receptor-datagramas** (valida, publica, responde 202) → RabbitMQ → **consumidor-datagramas** (persiste, detecta críticos) → **servidor-aplicacion** (API/SSE/UI). **maestro-analitica** + **worker-balance** (×3) para el balance anual.

## Estilos arquitectónicos (macro)
- **Orientado a eventos / mensajería (broker de mensajes)**: desacopla ingesta, persistencia y notificación.
- **Cliente-servidor en capas** (presentación, aplicación, dominio, datos) para la aplicación web.
- **Pipeline/Master-Worker** para el análisis histórico.
Cada uno se justifica en la ficha del informe (12).

## Patrones y driver (detalle de implementación en 13)
| Patrón | Dónde | Driver |
|---|---|---|
| Proxy (Protection) | nginx + `ProxyProteccionIngesta` | Seguridad |
| Asynchronous Queuing | receptor → `cola.lecturas` / `cola.criticos` (+ DLQ) | Rendimiento y escalabilidad (QAW-1) |
| Reliable Messaging | Outbox/Inbox + confirmaciones en críticos | Fiabilidad de alarmas (QAW-2) |
| Observer | alarmas → sesiones SSE por zona | Latencia de notificación (QAW-3) |
| MVC | servidor-aplicacion | Modificabilidad |
| Thread Pool | consumidor y receptor | Rendimiento |
| Producer-Consumer | búfer acotado en el consumidor | Eficiencia y contrapresión |
| Master-Worker + Separable Dependencies | maestro-analitica + 3 workers | Tiempo del análisis anual |

RabbitMQ implementa Asynchronous Queuing y mensajería fiable; **no se rotula como Broker** (el Broker del curso es un directorio de localización). Broker se evaluó y se descartó (13 §4). QAW-4 se cubre con el contrato JSON/HTTP, MVC y la lista de eventos administrable.

Topología: exchange `smartgrid.telemetria` (topic; claves `lectura.*`, `critico.*`), `smartgrid.notificaciones` (fanout), `smartgrid.analitica`. Colas: `cola.lecturas`, `cola.criticos`, `cola.trabajos-balance`, `cola.resultados-balance`, `cola.lecturas.dlq`.

## Requisitos
- RF-25 Receptor responde 202 sin esperar persistencia; 503 si la cola supera el límite.
- RF-26 Críticos van por `cola.criticos` con mensajes persistentes y ack manual.
- RF-27 Consumidor idempotente por `(meter_id, timestamp)`.
- RF-28 Maestro crea una tarea autocontenida por (transformador, mes) (13 §9); workers (SPMD, MIMD) calculan y devuelven resultados; el maestro consolida.
- RF-28b La notificación de alarma llega solo a los operadores cuya `asignacion_zona` incluye el circuito de la alarma (CUC: Notificar la alarma).
- RF-29 Si un worker falla, la tarea sin ack se reencola.
- RF-30 (P2, solo si el profesor lo exige) `broker-registro` según 13 §4.
- RF-30b DLQ obligatoria para `cola.lecturas`.

## AC
- AC-07-1 Bajo la ráfaga QAW-1 y sin fallos inducidos, aceptados (202) = persistidos.
- AC-07-2 Matar el consumidor 10 s y reiniciarlo: 0 críticos perdidos ni duplicados; las pérdidas de normales se reportan aparte (política At-Most-Once de NORMAL, ver 13 §6).
- AC-07-3 Matar un worker durante el análisis: el resultado final sigue completo e idéntico.
- AC-07-4 Notificación a 30 suscriptores SSE con p95 dentro del objetivo de 09.
