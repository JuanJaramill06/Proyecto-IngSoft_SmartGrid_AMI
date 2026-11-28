# 14 – Reparto de trabajo (A = Juliana, B = Jaramillo)

Sigue el reparto del plan de trabajo (Plan_Proyecto_Final_SmartGrid_AMI.docx). Los horarios siguen siendo los del plan; aquí solo se asigna **quién es dueño de qué especificación y módulo**. El dueño escribe el código (con IA, registrando prompts) y su propia prueba; el otro revisa.

## Trabajo conjunto al inicio (primera hora)
Repo y estructura, stack, `docker`, y los contratos que los separan: 01 (datagrama), nombres de colas y exchanges (07), esquema SQL (03). Nadie empieza a codificar su parte sin tener esos tres acordados.

## Reparto por especificación
| Spec | Dueño | Apoya | Notas |
|---|---|---|---|
| 01 Contrato y `Validador` | A | B | A escribe el validador y los 30 casos de prueba |
| 02 `nucleo` (dominio y analítica) | A | B | A: `dominio`, `analitica`; B: `persistencia` |
| 03 Base de datos | B | A | B: `init.sql`, particiones, cargas; A: carga de históricos con validación |
| 04 Monolito | B | A | Flujo síncrono, estado de red, alarmas, consola |
| 05 Simulador | A | – | Tres tipos de dispositivo, ráfagas, reintentos, semilla |
| 06 Analítica | A | B | Secuencial en el monolito y base del Master-Worker |
| 07 Distribuido: receptor, consumidor, ICE/IceStorm/IceGrid | B | A | Broker, Async Queuing, Reliable Messaging (Outbox/Inbox), Thread Pool, Producer-Consumer, DLQ (D-20/D-21) |
| 07 Distribuido: maestro y workers | A | B | Master-Worker + Separable Dependencies |
| 08 Aplicación P0 (sesión, ingesta, alarmas, SSE, atender, catálogo) | B | A | Observer, MVC, Proxy en código |
| 08 Aplicación P0 (balance, cargas) | A | – | Endpoints que llaman a la analítica |
| 08 Aplicación P1 (usuarios/roles/permisos, asignación de zonas, panel por zona, mapa) | A (CRUD y asignación) / B (panel y mapa) | – | Solo si hay tiempo; corte sábado 5 PM |
| 09 Pruebas y métricas | A | B | A: scripts, escenarios, CSV; B: ejecuta en turno y valida |
| 10 Despliegue | A (distribuido) / B (monolito) | – | Cada uno su `docker-compose.yml` y scripts |
| 11 Trazabilidad | A | B | Se mantiene viva mientras avanza el código |
| 12 Informe | ver abajo | – | |
| 13 Patrones en código | cada dueño de su patrón | – | Ver tabla siguiente |

## Dueño de cada patrón (debe poder explicarlo en la sustentación)
| Patrón | Dueño |
|---|---|
| Proxy | B |
| Observer | B |
| MVC | B |
| Asynchronous Queuing | B |
| Reliable Messaging | B |
| Thread Pool | B |
| Producer-Consumer | B |
| Master-Worker + Separable Dependencies | A |
| **Broker (ICE/IceGrid)** | B (ingesta) / A (localización del maestro-analitica) — **implementado, D-20/D-21**, ya no evaluado-y-descartado |
| (evaluado y descartado) Fork/Join | A (redacta la justificación) |

**Cuidado:** B carga con casi todos los patrones, y ahora también con IceGrid/IceStorm en vez de RabbitMQ (D-20). Para la defensa individual, A debe entender los de B y B el Master-Worker (incluida la localización vía Broker); la revisión cruzada del plan sirve para eso. Si B va justo de tiempo, A toma Observer (SSE por zona) después de terminar el maestro y los workers.

## Informe (según el plan)
| Sección | Dueño |
|---|---|
| 1 Retroalimentación | A |
| 2 Drivers y QAW | A |
| 3 Estilos y patrones (fichas) | A, con el código de cada patrón que le pase B |
| 4 Vistas UML (CUC y despliegue) | A |
| 5 Resultados y conclusiones | B (tablas y gráficas), A revisa |
| 6 Anexo IAG | ambos, cada uno sus prompts |
| README y scripts | B |
| Empaquetado y subida a Intu | B empaqueta, A sube |

## Acuerdos entre ambos
- Cada cambio al contrato (01, colas, SQL) se avisa y se actualiza en la especificación antes del código.
- Commits pequeños a ramas distintas y mezcla frecuente; no se trabaja dos personas en el mismo archivo.
- Cada uno registra sus prompts en su sección de `docs/iag/prompts.md`.
