# Especificaciones – Smart Grid AMI (Ingeniería de Software IV, ICESI)

Grupo: Juliana y Jaramillo. Entrega: domingo 29-nov-2026, ~8 PM (Intu). Defensa individual en vivo.

## Cómo usar este paquete
Cada archivo es una especificación autocontenida. Se le entrega a la IA **una a la vez**, en el orden de la tabla, y se registra el prompt usado en `docs/iag/prompts.md` (anexo IAG Nivel 3). La 07 y la 13 se entregan juntas (la 13 detalla cómo se implementa cada patrón de la 07). Una especificación se da por cerrada solo cuando se cumplen todos sus criterios de aceptación (AC).

| Orden | Archivo | Qué define | Prioridad |
|---|---|---|---|
| 0 | 00-contexto.md | Alcance, glosario, reglas globales, stack | P0 |
| 1 | 01-contrato-datagrama.md | Datagrama, catálogo de eventos, validación | P0 |
| 2 | 02-nucleo-dominio.md | Librería compartida `nucleo` (dominio, persistencia, analítica) | P0 |
| 3 | 03-base-de-datos.md | Esquema PostgreSQL particionado por mes | P0 |
| 4 | 04-monolito.md | Arquitectura base (1 proceso, síncrona) | P0 |
| 5 | 05-simulador.md | Simulador AMI (carga y ráfagas) | P0 |
| 6 | 06-analitica.md | Balance de energía anual (método, umbral) | P0 |
| 7 | 07-distribuido.md | Arquitectura refinada (patrones) | P0 |
| 8 | 08-aplicacion.md | API REST, SSE, UI, roles, mapa (CUC) | P1 |
| 9 | 09-pruebas-metricas.md | Escenarios, métricas, QAW | P0 |
| 10 | 10-despliegue.md | Docker Compose, puertos, recursos | P0 |
| 11 | 11-trazabilidad.md | CUC ↔ componentes ↔ patrones ↔ AC ↔ rúbrica | P0 |
| 12 | 12-informe-entregables.md | Informe, QAW, fichas, diagramas, README, demo | P0 |
| 13 | 13-patrones-implementacion.md | Cómo se implementa cada patrón (participantes del curso → código) | P0 |
| 14 | 14-reparto.md | Quién es dueño de qué (Juliana / Jaramillo) | P0 |
| – | ../decisiones.md | Decisiones D-01… con motivo | P0 |

## Prioridades
- **P0**: sin esto no hay entrega defendible (implementación 35 %).
- **P1**: completa los CUC; se corta si a las 5 PM del sábado no está listo.
- **P2**: mejora (API externa, métricas extra); solo si sobra tiempo. `broker-registro` (ICE/IceGrid) ya **no** es P2: pasó a P0 obligatorio por D-20/D-21.

## Reglas de trabajo
1. Solo se implementa lo que está en el diagrama; el diagrama solo muestra lo implementado.
2. Ningún componente se agrega sin AC y sin fila en 11-trazabilidad.
3. Convención de IDs: `RF-xx` (funcional), `RNF-xx` (no funcional), `AC-xx` (aceptación), `D-xx` (decisión).
4. Compuerta viernes 8 PM: lo condicional (nginx, panel por zona, mapa, asignación de zonas) pasa a "dentro" o "fuera" y se actualiza el diagrama. Reliable Messaging, Async Queuing, Master-Worker, **Broker (ICE/IceGrid, D-20/D-21)** y la política de entrega son P0 y no se recortan.
