# Decisiones de diseño

| ID | Decisión | Motivo |
|---|---|---|
| D-01 | RabbitMQ (1 nodo) como broker | Soporta confirmaciones, ack manual y colas persistentes; simple de operar en una máquina |
| D-02 | Docker Compose | Reproducible en la máquina compartida, sin sudo |
| D-03 | HTTP/JSON + SSE | Simple de probar y medir; SSE basta para notificar a 30 operadores |
| D-04 | Java 17 + Spring Boot + Maven | Conocido por el equipo |
| D-05 | Librería `nucleo` compartida | Misma lógica en ambas arquitecturas; la diferencia medida es la arquitectura |
| D-06 | Partición mensual en PostgreSQL | El dataset está ordenado por mes; cada tarea del analizador toca una partición |
| D-07 | Energía mensual = max − min acumulado | Validado contra la referencia (T-101/enero: 3,49 %) |
| D-08 | Umbral ALTO_RIESGO = 10 % | Coincide con la referencia (42 de 960) |
| D-09 | Simulador en la misma máquina | Sin acceso a otra máquina de sala; se limita su CPU y se documenta |
| D-10 | 3 workers | 4 cores/8 hilos; más workers saturan el HDD |
| D-11 | CPU como límites (≈4,4 total) | Límites no son reservas; mismo presupuesto en ambas arquitecturas |
| D-12 | Broker (POSA 1, directorio de localización) evaluado y descartado; RabbitMQ = Asynchronous Queuing | Ningún disparador de la sesión 27 aplica (todo Java/HTTP/JSON en una máquina, DNS de Compose, workers pull); plan de reserva en 13 §4 |
| D-13 | Crítico continuo = umbral superado ≥ 3 meses consecutivos | La consigna pide "fugas o hurtos continuos" sin definir el criterio |
| D-14 | El análisis lee de PostgreSQL; la carga es el CUC "Cargar históricos" | El CUC la define como función del Admin; falta confirmar disco y meses a cargar |
| D-15 | `src/nucleo` como librería compartida junto a los tres módulos | La consigna pide tres módulos; la librería se documenta como dependencia común |
| D-16 | API externa no se implementa (P2) | QAW-4 se cubre con contrato JSON/HTTP, MVC y lista de eventos administrable |
| D-17 | "Grupo 5" del CUC (excluido por no estar ligado a R4 y R7) se cubre en CRC y despliegue | Lo dice la nota del diagrama; hay que saber cuál es |
| D-18 | Política de entrega: NORMAL At-Most-Once, CRÍTICO Exactly-Once (At-Least-Once + Inbox) | Sesión 27; compromiso entre I/O y garantía, medible en E3/E4 |
| D-19 | Fork/Join descartado; Separable Dependencies integrado en Master-Worker | El análisis es plano; la consolidación por circuito es la dependencia a separar |

## Supuestos a confirmar
Stack, repositorio privado (hoy es público), si los CSV pequeños pueden salir de la máquina 205m05, criterio de "continuo" (D-13), espacio en disco para cargar los históricos (D-14), qué es el grupo 5 (D-17) y la granularidad del balance de referencia.
