# 09 – Pruebas y métricas (validación experimental)

## Entorno de las corridas (D-24/D-25)
Toda corrida de esta spec que vaya al informe se ejecuta **dentro** del PC del laboratorio de la universidad (es la máquina de RNF-07 y tiene el dataset): sistema bajo prueba y simulador corren ahí, no en un portátil del equipo. ZeroTier + SSH solo se usan para conectarse a esa máquina y lanzar/parar la corrida (D-25); por eso su latencia ya no es parte del entorno medido, y cada corrida solo registra que la sesión SSH estaba activa (ver 10 §Red).

## Métricas
Throughput (msg/s), latencia de respuesta p50/p95/p99, latencia extremo a extremo (envío→persistido) p50/p95/p99, tasa de éxito / rechazo / pérdida, latencia de notificación a 30 operadores, tiempo de carga del mapa con 30 operadores conectados, tiempo del análisis anual, CPU/RAM, y para seguridad (QAW-3): % de accesos rechazados sin autenticar, intentos hasta el bloqueo de cuenta, consultas no autorizadas exitosas, estados falsos aplicados y tiempo hasta la alerta al administrador.

## Escenarios (cada uno en monolito y distribuido, misma semilla y presupuesto)
| ID | Escenario | Qué mide | QAW |
|---|---|---|---|
| E1 | Carga sostenida (24 msg/s) 10 min | Línea base de latencia | – |
| E2 | Hora pico: 1.000 dg/s 1 h de fondo + 500 `LAST_GASP` de un circuito en 1 min + 30 operadores consultando el mapa a la vez | Throughput, % alarmas <5 s, datagramas confirmados perdidos, tiempo de carga del mapa | QAW-1 |
| E3 | Escalera de crecimiento: 250, 1.000, 2.500 y 5.000 dg/s, 60 s cada escalón, hasta 62 M dg/día equivalentes | Throughput, rechazo, pérdida vs volumen, indisponibilidad | QAW-2 |
| E4 | Falla del consumidor 10 s | Pérdida de críticos | AC-07-2 |
| E5 | 30 operadores conectados, carga normal | Latencia de notificación, tiempo de carga del mapa | QAW-1 |
| E6 | Análisis anual (monolito secuencial vs distribuido) con todos los transformadores | Tiempo (objetivo <4 h a 2M medidores), CPU, RAM, corrección | QAW-2 |
| E7 | Modificabilidad/Interoperabilidad: añadir un código de evento sin tocar código y sumar un tipo de dispositivo que envía el mismo JSON; reubicar `maestro-analitica` vía IceGrid | Cambios de código/configuración y tiempo | QAW-4 |
| E8 | Fallo inducido (consumidor/worker) | Success rate vs missing rate | AC-07-3 |
| E9 | Seguridad: 100 intentos de contraseña/min contra `/api/auth/login`; con una sesión válida, intentos de `GET /api/circuitos/{id}` y `POST /api/eventos` (estado falso de corte) sobre circuitos no asignados; 2.500 dg/s de fondo y 30 operadores conectados | % accesos sin autenticar rechazados, bloqueo a los 5 intentos, consultas no autorizadas exitosas (debe ser 0), estados falsos aplicados al mapa (debe ser 0), tiempo hasta la alerta al administrador, tiempo de carga del mapa | QAW-3 |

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
