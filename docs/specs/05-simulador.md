# 05 – Simulador AMI

Programa `src/simulador-ami`. Simula **concurrentemente** tres tipos de dispositivo: Smart Meters (`SM-`), Macromedidores (`MACRO-T-`) y Terminales Portátiles de Campo (`TERM-`). Cada dispositivo simulado es un nodo de borde SISD (secuencia propia de datagramas); la concurrencia sale de un pool de hilos con varios dispositivos a la vez. Se ejecuta en la misma máquina que el sistema bajo prueba (D-09), con CPU limitada.

## Requisitos
- RF-14 Modo **continuo**: genera datagramas a tasa configurable (`--tasa`, msg/s).
- RF-15 Modo **ráfaga** (QAW-1): 2.500 datagramas/s durante `--duracion` s (≈ 24 msg/s reales ×~100).
- RF-16 Modo **crítico**: inyecta `LAST_GASP`/`TAMPER_ALARM` en proporción configurable (`--pct-criticos`).
- RF-17 Lee un CSV del dataset como fuente (secuencial, sin cargarlo completo) o genera datos sintéticos válidos.
- RF-18 Envía por HTTP al destino (`--destino`), registra por envío: `t_envio`, código de respuesta, latencia de respuesta, en `metricas/envios-<run>.csv`.
- RF-19b Eventos críticos de prueba: caída de tensión (VOLTAGE_SAG), sobrecarga (OVERLOAD), Last Gasp y tamper; los terminales emiten eventos de campo.
- RF-19d Eventos críticos con reintento y *backoff* hasta recibir 202 (primer salto de Reliable Messaging); modo `--red-inestable` que descarta o retrasa un porcentaje de envíos.
- RF-19c Parámetros: número de medidores, macros y terminales simulados, y destino (monolito o distribuido).
- RF-19 Semilla fija (`--semilla`) para repetir corridas idénticas en ambas arquitecturas.

## AC
- AC-05-0 Una corrida muestra datagramas de los tres tipos de dispositivo llegando a ambos destinos.
- AC-05-1 La tasa real alcanzada está dentro de ±5 % de la pedida (se reporta).
- AC-05-2 Dos corridas con la misma semilla producen la misma secuencia de datagramas.
- AC-05-3 El CSV de salida incluye todos los envíos, incluso los rechazados.
