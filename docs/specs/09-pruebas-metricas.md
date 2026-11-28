# 09 – Pruebas y métricas (validación experimental)

## Métricas
Throughput (msg/s), latencia de respuesta p50/p95/p99, latencia extremo a extremo (envío→persistido) p50/p95/p99, tasa de éxito / rechazo / pérdida, latencia de notificación a 30 operadores, tiempo del análisis anual y CPU/RAM.

## Escenarios (cada uno en monolito y distribuido, misma semilla y presupuesto)
| ID | Escenario | Qué mide |
|---|---|---|
| E1 | Carga sostenida (24 msg/s) 10 min | Línea base de latencia |
| E2 | Ráfagas a varios volúmenes: 250, 1.000, 2.500 (QAW-1) y 5.000 dg/s, 60 s cada una | Throughput, rechazo, pérdida vs volumen |
| E3 | Críticos bajo ráfaga (LAST_GASP) | Entrega y latencia de alarmas |
| E4 | Falla del consumidor 10 s | Pérdida de críticos |
| E5 | 30 operadores conectados | Latencia de notificación |
| E6 | Análisis anual (monolito secuencial vs distribuido) | Tiempo, CPU, RAM, corrección |
| E7 | Modificabilidad/Interoperabilidad: añadir un código de evento sin tocar código y sumar un tipo de dispositivo que envía el mismo JSON | Cambios de código/configuración y tiempo |
| E8 | Fallo inducido (consumidor/worker) | Success rate vs missing rate |

## Requisitos
- RF-45 Cada corrida guarda resultados en `metricas/<escenario>-<arq>-<fecha>.csv` y un resumen.
- RF-46 Se repite cada escenario 3 veces; se reporta mediana.
- RF-47 Pérdida = aceptados (202) − persistidos, verificada por consulta a la BD.
- RNF-11 Objetivos a fijar con la primera corrida del monolito (línea base) antes de definir los del distribuido; quedan en `metricas/objetivos.md`.

- RF-48 Guion de demostración en vivo (≤ 15 min): levantar monolito y distribuido, simulador, alarma en pantalla y análisis (modo demo) en `docs/demo.md`.

## AC
- AC-09-1 Todos los escenarios se ejecutan con un único script por arquitectura.
- AC-09-2 El informe compara ambas arquitecturas con tabla y gráficas y conclusiones atadas a los drivers.
- AC-09-3 Las corridas son reproducibles (semilla, versiones y recursos documentados).
