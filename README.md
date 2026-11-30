# Smart Grid AMI — Proyecto Final (Ingeniería de Software IV, 09775)

Arquitectura distribuida, patrones y simulación para un sistema de **telemetría masiva y balance
energético** de una red eléctrica inteligente (Smart Grid AMI): ingesta en tiempo real de
datagramas de Smart Meters, macromedidores y terminales de campo, detección y notificación de
alarmas críticas, panel operativo por zona y análisis de pérdidas no técnicas por transformador y
circuito.

El proyecto entrega **dos implementaciones funcionalmente equivalentes** (misma API HTTP) para
comparar experimentalmente una arquitectura distribuida refinada con patrones contra una línea
base monolítica.

## Estructura del paquete

| Carpeta | Contenido |
|---|---|
| `docs/` | Informe (`docs/informe/`), diagramas (`docs/diagramas/`), resultados experimentales (`docs/resultados/`), guion de la demo (`docs/demo.md`), decisiones de diseño (`docs/decisiones.md`) y especificaciones (`docs/specs/`) |
| `model/` | `SmartGrid AMI Architecture.vpp` (Visual Paradigm): diagramas `deployment` y `cuc` |
| `src/monolito-base/` | Línea base monolítica: un solo proceso, flujo síncrono, sin colas ni distribución de carga |
| `src/arquitectura-distribuida/` | Arquitectura distribuida refinada: IceGrid (Broker), IceStorm (Asynchronous Queuing), Outbox/Inbox (Reliable Messaging), Thread Pool, Producer-Consumer y Master-Worker |
| `src/servidor-aplicacion/` | API HTTP, consola y SSE del lado distribuido (mismo contrato que el monolito) |
| `src/simulador-ami/` | Simulador concurrente de Smart Meters, macromedidores y terminales de campo |
| `src/nucleo/` | Dominio, validación y persistencia compartidos por los módulos |
| `db/` | Esquema (`init.sql`), configuración de PostgreSQL y cargas del dataset |
| `despliegue/` | Docker Compose de cada implementación |
| `scripts/` | Arranque, carga de datos, verificación de la demo y experimentos |

## Requisitos

Java 17, Maven 3.9 y Docker con Compose. Todo se ejecuta en el PC del laboratorio, donde está el
dataset (`~/ingesoft_iv_proyecto_final_datos/dataset_anual_completo`).

## 1. Compilar y probar

```bash
mvn test
```

Las pruebas de integración levantan su propio PostgreSQL embebido con el `db/init.sql` real.

## 2. Desplegar

Las dos implementaciones se ejecutan **una a la vez** en la misma máquina.

```bash
cp despliegue/monolito/.env.ejemplo despliegue/monolito/.env         # completar claves y SMARTGRID_DATASET_DIR
cp despliegue/distribuido/.env.ejemplo despliegue/distribuido/.env   # mismas claves de dispositivo

bash scripts/monolito/arrancar.sh       # o: bash scripts/distribuido/arrancar.sh
bash scripts/monolito/cargar-red.sh     # circuitos, transformadores, medidores y eventos de cuadrillas
bash scripts/monolito/humo.sh           # prueba de humo
bash scripts/monolito/parar.sh
```

Detalle de cada despliegue: [`despliegue/monolito/README.md`](despliegue/monolito/README.md) y
[`despliegue/distribuido/README.md`](despliegue/distribuido/README.md).

## 3. Cargar el dataset anual

```bash
bash scripts/cargar-historicos.sh monolito 3       # un mes (marzo); sin número carga el año completo
bash scripts/cargar-historicos.sh distribuido 3
```

Usa `COPY` sobre `telemetria_ami_piloto.csv` (47 GB). Un mes tarda ~1 h en el HDD del laboratorio.

## 4. Simulador

```bash
mvn -q -pl src/simulador-ami -am package -DskipTests

# Monolito (HTTP)
set -a; source despliegue/monolito/.env; set +a
java -jar src/simulador-ami/target/simulador-ami-1.0.0-ejecutable.jar --destino http://127.0.0.1:18081 \
    --tasa 24 --duracion 60 --medidores 640 --macros 80 --pct-criticos 0.02

# Distribuido (ICE vía IceGrid)
bash scripts/distribuido/simular.sh --tasa 24 --duracion 60 --medidores 640 --macros 80 --pct-criticos 0.02
```

Con `--dataset <ruta del CSV>` reenvía la telemetría real, mezclada por hora.

## 5. Reproducir los experimentos

```bash
nohup bash scripts/metricas/lote.sh > resultados/lote.log 2>&1 &   # E1, E2, E4 en las dos implementaciones
bash scripts/metricas/e6.sh monolito 3                                # E6: balance del mes
bash scripts/metricas/e6.sh distribuido 3
bash scripts/metricas/resumir.sh                                      # resultados/resumen.csv
```

Resultados de la entrega en [`docs/resultados/`](docs/resultados/) y análisis en
[`docs/informe/seccion-5-resultados.md`](docs/informe/seccion-5-resultados.md).

## 6. Demostración en vivo

```bash
export SMARTGRID_DEMO_CLAVE='<clave>'
bash scripts/verificar-demo.sh distribuido    # o monolito
```

Consola: `http://localhost:18080/operacion.html` (distribuido) o `http://localhost:18081/operacion.html`
(monolito) por túnel SSH. Guion completo en [`docs/demo.md`](docs/demo.md).

## Equipo

María Juliana Niño Galvis y Juan Fernando Jaramillo.
