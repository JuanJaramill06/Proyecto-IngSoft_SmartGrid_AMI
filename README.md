# Smart Grid AMI — Proyecto Final (Ingeniería de Software IV, 09775)

Arquitectura distribuida, patrones y simulación para un sistema de **telemetría masiva y balance
energético** de una red eléctrica inteligente (Smart Grid AMI): ingesta en tiempo real de
datagramas de Smart Meters/macromedidores/terminales de campo, detección y notificación de
alarmas críticas, panel operativo por zona, y análisis anual de pérdidas no técnicas por
transformador y circuito.

El proyecto entrega **dos implementaciones funcionalmente equivalentes** (RF-13, misma API) para
comparar experimentalmente una arquitectura distribuida refinada con patrones contra una línea
base monolítica:

| Módulo | Qué es |
|---|---|
| [`src/monolito-base`](src/monolito-base/README.md) | Línea base monolítica: un solo proceso, flujo síncrono, sin colas ni distribución de carga (RNF-10). |
| [`src/arquitectura-distribuida`](src/arquitectura-distribuida/README.md) | Arquitectura distribuida refinada: ZeroC ICE/IceGrid/IceStorm como Broker y Asynchronous Queuing, Reliable Messaging (Outbox/Inbox), Master-Worker, Protection Proxy, Thread Pool. |
| [`src/servidor-aplicacion`](src/servidor-aplicacion) | API/UI/SSE del lado distribuido (equivalente al monolito, mismo contrato HTTP). |
| [`src/simulador-ami`](src/simulador-ami/README.md) | Generador de carga concurrente (Smart Meters, macromedidores, terminales de campo) contra cualquiera de las dos implementaciones. |
| [`src/nucleo`](src/nucleo) | Dominio, validación y persistencia compartidos por los tres módulos de arriba (RF-13: misma lógica, distinta arquitectura). |

## Documentación

- [`docs/decisiones.md`](docs/decisiones.md): bitácora de decisiones de diseño con su motivo (D-01 en adelante).
- [`docs/specs/`](docs/specs/): especificación funcional y no funcional por tema (contrato de datagrama, dominio, base de datos, monolito, simulador, analítica, distribuido, aplicación/API, patrones, pruebas y métricas, trazabilidad, reparto del equipo).

## Despliegue y operación

Cada arquitectura se despliega con Docker Compose en la máquina de referencia del laboratorio
(D-24/D-25); los scripts de arranque, carga del listado de red y prueba de humo están documentados
en cada README de despliegue:

- [`despliegue/monolito/README.md`](despliegue/monolito/README.md)
- [`despliegue/distribuido/README.md`](despliegue/distribuido/README.md)

## Compilar y probar todo

```bash
mvn test       # compila y corre las pruebas de los cinco módulos (nucleo, monolito-base,
               # servidor-aplicacion, arquitectura-distribuida, simulador-ami)
```

Las pruebas de integración levantan su propio PostgreSQL 16 embebido (con el `db/init.sql` real);
no hace falta Docker para correr `mvn test`. El arranque real (despliegue completo, IceGrid, el
simulador contra un entorno vivo) sí lo necesita — ver los README de `despliegue/`.

## Equipo y reparto

Proyecto de equipo (`docs/specs/14-reparto.md`): Juliana Niño Galvis y Juan Jaramillo. El reparto
por especificación/módulo, con quién es dueño y quién apoya, está documentado en ese archivo.
