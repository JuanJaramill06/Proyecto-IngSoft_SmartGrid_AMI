# 11 – Trazabilidad

## CUC → componente → spec → AC (los 33 casos de uso del diagrama)
| Paquete | Caso de uso | Componente | Spec | AC |
|---|---|---|---|---|
| Seguridad | Iniciar sesión / Cerrar sesión | servidor-aplicacion (+ Proxy) | 08 | AC-08-1 |
| Seguridad | Administrar roles, usuarios y permisos | servidor-aplicacion | 03, 08 | AC-08-1 |
| Datos | Cargar listado red | cargador (servidor-aplicacion/CLI) | 03, 08 | AC-03-1, AC-03-5 |
| Datos | Cargar históricos | cargador con validación por fila | 03, 08 | AC-03-4 |
| Datos | Transmitir telemetría | receptor / monolito | 01, 07 | AC-01-1, AC-07-1 |
| Datos | Extraer campos (formato verificado) | `Validador` | 01, 02 | AC-01-1 |
| Datos | Descartar datagrama inválido | `Validador` + contador | 01 | AC-01-1 |
| Datos | Combinar datos red | receptor (topología en memoria) | 01 | RF-01b |
| Datos | Persistir datagramas | consumidor / monolito | 02, 03 | AC-01-2, AC-03-2 |
| Eventos | Registrar evento | receptor, `POST /api/eventos` | 01, 08 | AC-01-3 |
| Eventos | Persistir eventos | consumidor | 03 | AC-07-1 |
| Eventos | Actualizar estado | consumidor / `estado_red` | 03 | AC-08-2 |
| Eventos | Consultar lista de eventos | catálogo | 01, 08 | RF-01c |
| Eventos | Administrar lista de eventos | servidor-aplicacion | 08 | RF-33 |
| Eventos | Registrar alarma / Persistir alarma | consumidor (`topic.criticos` vía ICE/IceStorm) | 07 | AC-07-2 |
| Eventos | Notificar la alarma | SSE por zona (Observer) | 07, 08 | AC-07-4 |
| Eventos | Atender alarma | servidor-aplicacion | 08 | AC-08-3 |
| Asignación | Asignar circuitos y zonas | servidor-aplicacion | 08, 03 | AC-08-1 |
| Asignación | Consultar asignación de zona | servidor-aplicacion | 08 | AC-08-3 |
| Asignación | Visualizar zonas asignadas | UI (circuito/alarma seleccionados) | 08 | AC-08-3 |
| Asignación | Consultar detalle circuito | servidor-aplicacion | 08 | AC-08-3 |
| Asignación | Visualizar estado de la red (mapa) | UI + `estado_red` | 08 | AC-08-2 |
| Pérdidas | Estimar balance y pérdidas mensuales (+7 incluidos y Consultar resultados) | maestro + workers / monolito | 06, 07 | AC-06-1, AC-07-3 |

Fuera del CUC: la API externa quedó como P2 sin implementar (D-16). Grupo 5 del CUC: ver D-17.
Detalle de cada patrón: 13-patrones-implementacion.md.

## Driver → patrón → métrica
| QAW | Driver | Patrón | Escenario | Métrica |
|---|---|---|---|---|
| QAW-1 (hora pico, corte masivo) | Rendimiento y Concurrencia | Async Queuing (IceStorm), Thread Pool, Observer | E2, E5 | % alarmas <5 s, datagramas perdidos, carga del mapa <2 s con 30 operadores |
| QAW-2 (crecimiento 800k→2M) | Escalabilidad y Rendimiento | Async Queuing, Master-Worker (Broker/IceGrid) | E3, E6 | throughput vs volumen, 0 indisponibilidad, balance <4 h |
| QAW-3 (acceso indebido al mapa) | Seguridad y Rendimiento | Proxy (bloqueo de cuenta + roles/zona) | E9, pruebas 08 | % accesos rechazados, intentos hasta bloqueo, consultas/estados falsos (0), tiempo de alerta |
| QAW-4 (interoperabilidad) | Interoperabilidad/Modificabilidad | contrato JSON/HTTP, MVC, lista de eventos, **Broker (ICE/IceGrid, implementado — D-20/D-21)** | E7, AC-07-5 | cambios y tiempo, reubicación transparente |
| (confiabilidad de críticos, transversal) | Fiabilidad | Reliable Messaging (Outbox/Inbox sobre ICE) | E4, AC-07-2 | pérdida de críticos |

## Rúbrica
- Drivers/QAW 15 % → 09, tabla de drivers.
- Patrones 25 % → 07 + diagrama de patrones.
- Diseño global UML 25 % → diagramas de despliegue y componentes alineados con 10.
- Implementación y validación 35 % → 04–09.
- IAG Nivel 3: log de prompts por especificación en `docs/iag/prompts.md`.

## Consigna → especificación
| Exigencia de la consigna | Spec |
|---|---|
| Correcciones CUC y Deployment | 12 §1 |
| Drivers, QAW 6 partes, trade-offs | 12 §2, 09 |
| Estilos y patrones con fichas a-d | 07, 12 §3 |
| Deployment UML 2.5 con Flynn | 10, 12 §4 |
| Monolito base síncrono | 04 |
| Distribuido refinado | 07 |
| Simulador concurrente (SM, macro, terminal) | 05 |
| Balance mensual por Tk y Cj, críticos | 06, 03 |
| Monitoreo en tiempo real por zona | 08 |
| Validación comparativa | 09 |
| Estructura de entrega, README, demo | 12 |
