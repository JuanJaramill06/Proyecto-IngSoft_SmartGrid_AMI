# 00 – Contexto, alcance y reglas globales

## Objetivo
Construir y comparar dos implementaciones de un sistema AMI (Advanced Metering Infrastructure): (A) **monolito base** y (B) **arquitectura distribuida refinada** con patrones, y demostrar con métricas cuál cumple mejor los drivers (QAW), además del balance de energía anual sobre el dataset (~47,3 GB).

## Alcance
Dentro: ingesta de datagramas de medidores, persistencia, alarmas a operadores, balance anual de pérdidas por transformador, administración (usuarios, roles, permisos, asignación de zonas, catálogo de eventos), eventos de cuadrillas y terminales de campo, panel por zona y mapa, pruebas de carga y métricas.
Fuera: hardware real de medidores, facturación, autenticación corporativa externa.

## Glosario
- **Datagrama**: lectura de un medidor cada 30 s.
- **Macro-medidor**: medidor del transformador (`MACRO-T-xxx`).
- **Pérdida**: (energía macro − suma energía medidores) / energía macro.
- **Crítico**: evento `LAST_GASP`, `TAMPER_ALARM`, `OVERLOAD`.

## Stack (decisiones D-02…D-04, D-20/D-21)
Java 17, Spring Boot 3.x, Maven; PostgreSQL 16; **ZeroC ICE 3.7 (Java mapping)** para todo el middleware interno del distribuido (sustituye a RabbitMQ, D-20); nginx; Docker Compose; HTTP/JSON + SSE (API externa/UI del `servidor-aplicacion`, sin cambios).

## Reglas globales
- RNF-01 Mismo presupuesto de recursos para monolito y distribuido (comparación justa).
- RNF-02 Toda configuración por variables de entorno; sin secretos en el repo.
- RNF-03 Cada servicio expone `/salud` (HTTP 200 si listo).
- RNF-04 Logs en JSON a stdout con `meter_id` y `correlation_id` cuando aplique.
- RNF-05 Marcas de tiempo en UTC, ISO-8601.
- RNF-06 El código de dominio no depende de Spring (lo usa `nucleo`).
- RNF-07 Máquina de pruebas: 4 cores/8 hilos, 31 GB RAM, disco HDD; evitar I/O aleatorio. Es el PC del laboratorio de la universidad (D-24), no una máquina del equipo: toda corrida oficial de métricas (09) se ejecuta **dentro** de ella (sistema bajo prueba y simulador, D-25), no solo las que usan el dataset completo; ZeroTier + SSH solo sirven para conectarse y operarla.

## AC globales
- AC-00-1 `docker compose up` levanta cada despliegue sin pasos manuales extra.
- AC-00-2 Todo el código compila con `mvn -q package` desde la raíz.
- AC-00-3 Cada especificación tiene su fila en 11-trazabilidad.
