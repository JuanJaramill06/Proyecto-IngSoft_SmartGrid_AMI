# 04 – Monolito base (referencia de comparación)

Un solo proceso Spring Boot, flujo **síncrono**: recibe → valida → inserta → (si crítico) genera alarma → responde. Sin broker, sin colas, sin hilos dedicados más allá del servidor web.

## Requisitos
- RF-10 `POST /api/datagramas` ejecuta todo el flujo en la misma petición y responde tras persistir.
- RF-11 Alarmas críticas se guardan en `alarma` y se notifican por SSE dentro del mismo proceso.
- RF-12 Balance anual se calcula en un solo hilo (recorrido secuencial por mes).
- RF-13 Reutiliza `nucleo` y la API de 08-aplicacion.
- RNF-10 Es deliberadamente simple: no se optimiza para no sesgar la comparación.

## AC
- AC-04-1 Procesa 1 datagrama normal y 1 crítico end-to-end con alarma visible.
- AC-04-2 Bajo ráfaga se documentan (no se ocultan) rechazos/latencias: es el punto de comparación.
- AC-04-3 Balance anual medido en tiempo total y CPU/RAM.
