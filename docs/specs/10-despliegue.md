# 10 – Despliegue (Docker Compose)

Dos proyectos Compose independientes: `smartgrid_mono` y `smartgrid_dist`. No se ejecutan al mismo tiempo durante las mediciones.

## Red (D-24/D-25)
El PC del laboratorio de la universidad **es** la máquina de pruebas de RNF-07 (4 cores/8 hilos, 31 GB RAM, HDD) y tiene el dataset (~47,3 GB). Toda corrida que vaya al informe —no solo las que usan el dataset completo— se hace **dentro** de ese PC: Compose, PostgreSQL, IceGrid y el simulador corren ahí (D-09), para que monolito y distribuido se comparen en el mismo hardware (RNF-01). D-25 precisa D-24: ZeroTier + SSH solo sirven para llegar a esa máquina y operarla (`docker compose`, `scripts/`, `nohup`); el tráfico del sistema bajo prueba nunca cruza la VPN. Consecuencias:
- Los puertos de la tabla siguiente siguen ligados a `127.0.0.1` (no se exponen a la VPN); los servicios se encuentran entre sí por el DNS interno de Compose, nunca por la IP de ZeroTier.
- Todo host/IP de PostgreSQL, IceGrid Registry, etc. en `docker-compose.yml` y en `config/distribuida/*.config` igual se parametriza por variable de entorno (p. ej. `SMARTGRID_DB_HOST`, `Ice.Default.Locator`); no por estar en la VPN, sino para poder apuntar a otra máquina sin recompilar si algún día se necesita.
- Correr algo en el portátil propio (p. ej. el sintético pequeño) solo vale como ensayo de desarrollo; ningún número de ahí entra al informe.
- La latencia de ZeroTier **ya no** es parte del entorno medido (eso era D-24 antes de D-25): solo se registra en cada corrida de métricas (09) que la sesión SSH hacia el PC del laboratorio estaba activa.

## Puertos
nginx 18080 (distribuido) · monolito 18081 · **IceGrid Registry** 127.0.0.1:14061 (cliente) / 127.0.0.1:14062 (servidor/admin) · Postgres 127.0.0.1:15432 (dist) / 15433 (mono).

*(D-20: reemplaza el puerto de gestión de RabbitMQ 18672 de versiones anteriores de esta spec.)*

## Presupuesto de recursos (igual para ambos; límites, no reservas)
Fase tiempo real (suma 4,4 CPU incluyendo simulador; son límites, no reservas):
| Servicio | CPU | RAM |
|---|---|---|
| PostgreSQL | 1,5 | 6 GB |
| IceGrid Registry | 0,3 | 512 MB |
| receptor | 0,7 | 1 GB |
| consumidor | 0,8 | 2 GB |
| servidor-aplicacion | 0,3 | 1 GB |
| nginx | 0,2 | 128 MB |
| simulador | 0,6 | 1 GB |

*(IceGrid Registry pesa menos que RabbitMQ (0,5→0,3 CPU; 2 GB→512 MB), así que el margen se traslada al receptor, que ahora además sostiene el adapter ICE: 0,5→0,7 CPU. La suma total de la fase se mantiene en 4,4 CPU.)*

Fase análisis anual (el tráfico en vivo está detenido): PostgreSQL 1,5 + IceGrid Registry 0,2 + maestro 0,2 + 3 workers × 0,5 + servidor-aplicacion 0,2 = 3,6 CPU; RAM ≈ 6 + 0,5 + 1 + 3 + 1 GB.
El monolito recibe la misma bolsa total: un contenedor de aplicación con la suma de receptor, consumidor, servidor-aplicacion, IceGrid Registry y nginx (2,3 CPU, 5,6 GB) más PostgreSQL y simulador iguales. En el análisis anual usa un solo hilo.

## Taxonomía de Flynn y almacenamiento (un diagrama de despliegue por arquitectura)
**Monolito** (diagrama pequeño):
- SISD: dispositivos y simulador en el borde; el análisis anual, que corre secuencial en un solo hilo.
- Un solo nodo centralizado para ingesta, estado y alarmas. Su servidor web usa el pool de hilos por defecto, sin ajustar ni distribuir; si preguntan, se reconoce que es concurrente pero acoplado a un único proceso, que es lo que lo hace línea base.
- Almacenamiento: un PostgreSQL con la misma partición mensual.

**Distribuido:**
- SISD: dispositivos y simulador en el borde.
- MIMD: consumidor multi-hilo y workers del balance (SPMD sobre particiones distintas).
- SIMD: no se modela explícitamente.
- Almacenamiento: un nodo PostgreSQL con particionamiento mensual de la serie de tiempo (`lectura`) y esquema relacional; el diagrama lo rotula así.

## Requisitos
- RF-38 `despliegue/distribuido/docker-compose.yml` y `despliegue/monolito/docker-compose.yml`.
- RF-39 Healthchecks y `depends_on: condition: service_healthy`.
- RF-40 Volúmenes de Postgres en disco local; el dataset se monta solo-lectura.
- RNF-12 Máquina compartida: sin sudo, sin tmux; procesos largos con `nohup`.
- RNF-13 Cada componente del diagrama de despliegue existe como servicio Compose; lo condicional se decide en la compuerta del viernes 8 PM.

- RF-41 `scripts/` con arranque, carga de dataset, corrida de cada escenario y parada; todo explicado paso a paso en el `README.md` raíz.

## AC
- AC-10-1 `docker compose up -d` deja todo sano en < 3 min.
- AC-10-2 `docker stats` durante E2 no supera los límites declarados.
- AC-10-3 El diagrama de despliegue coincide servicio por servicio con los Compose.
