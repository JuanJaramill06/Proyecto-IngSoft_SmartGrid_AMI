# Decisiones de diseño

> **Aviso (ver D-20/D-21):** D-01 y D-12 quedaron **superadas** por instrucción explícita
> del equipo: el proyecto usa **ZeroC ICE** para todo el middleware distribuido, no
> RabbitMQ. Se dejan tachadas aquí por trazabilidad (para que quede registro de qué se
> evaluó y por qué cambió), no porque sigan vigentes.

| ID | Decisión | Motivo |
|---|---|---|
| ~~D-01~~ | ~~RabbitMQ (1 nodo) como broker~~ — **reemplazada por D-20** | ~~Soporta confirmaciones, ack manual y colas persistentes; simple de operar en una máquina~~ |
| D-02 | Docker Compose | Reproducible en la máquina compartida, sin sudo |
| D-03 | HTTP/JSON + SSE (API externa/UI) | Simple de probar y medir; SSE basta para notificar a 30 operadores. El middleware *interno* entre servicios pasa a ser ICE (D-20) |
| D-04 | Java 17 + Spring Boot + Maven | Conocido por el equipo; Spring Boot queda para `servidor-aplicacion` (API/SSE/UI) y el monolito, ICE para la comunicación interna del distribuido |
| D-05 | Librería `nucleo` compartida | Misma lógica en ambas arquitecturas; la diferencia medida es la arquitectura |
| D-06 | Partición mensual en PostgreSQL | El dataset está ordenado por mes; cada tarea del analizador toca una partición |
| D-07 | Energía mensual = max − min acumulado | Validado contra la referencia (T-101/enero: 3,49 %) |
| D-08 | Umbral ALTO_RIESGO = 10 % | Coincide con la referencia (42 de 960) |
| D-09 | Simulador en la misma máquina | Sin acceso a otra máquina de sala; se limita su CPU y se documenta |
| D-10 | 3 workers | 4 cores/8 hilos; más workers saturan el HDD |
| D-11 | CPU como límites (≈4,4 total) | Límites no son reservas; mismo presupuesto en ambas arquitecturas |
| ~~D-12~~ | ~~Broker (POSA 1) evaluado y descartado; RabbitMQ = Asynchronous Queuing~~ — **revertida por D-20/D-21** | ~~Ningún disparador de la sesión 27 aplica...~~ Instrucción explícita: usar ICE "para todo". El plan de reserva de 13 §4 (`broker-registro` + IceGrid) pasa de P2 a **P0 implementado** |
| D-13 | Crítico continuo = umbral superado ≥ 3 meses consecutivos | La consigna pide "fugas o hurtos continuos" sin definir el criterio |
| D-14 | El análisis lee de PostgreSQL; la carga es el CUC "Cargar históricos" | El CUC la define como función del Admin; falta confirmar disco y meses a cargar |
| D-15 | `src/nucleo` como librería compartida junto a los tres módulos | La consigna pide tres módulos; la librería se documenta como dependencia común |
| D-16 | API externa no se implementa (P2) | QAW-4 se cubre con contrato JSON/HTTP, MVC y lista de eventos administrable |
| D-17 | "Grupo 5" del CUC (excluido por no estar ligado a R4 y R7) se cubre en CRC y despliegue | Lo dice la nota del diagrama; hay que saber cuál es |
| D-18 | Política de entrega: NORMAL At-Most-Once, CRÍTICO Exactly-Once (At-Least-Once + Inbox) | Sesión 27; compromiso entre I/O y garantía, medible en E3/E4 |
| D-19 | Fork/Join descartado; Separable Dependencies integrado en Master-Worker | El análisis es plano; la consolidación por circuito es la dependencia a separar |
| D-20 | **ZeroC ICE (middleware de objetos distribuidos) reemplaza a RabbitMQ en todo el distribuido** | Instrucción explícita del equipo ("usa ICE sí o sí, para todo"); reemplaza D-01. IceGrid hace de **Broker** (registro/localización, POSA 1); IceStorm hace de **Asynchronous Queuing** (temas pub/sub en lugar de colas AMQP); la **Reliable Messaging** (Outbox/Inbox) se mantiene igual mas se transporta sobre invocaciones ICE *twoway* con reintento en vez de confirms de RabbitMQ |
| D-21 | El Broker (patrón POSA 1 de la sesión 27) se **implementa** con ICE/IceGrid, ya no se descarta | Revierte D-12. Se aplica tanto en ingesta (receptor↔consumidor) como en analítica (maestro↔workers), por instrucción explícita; `Client-Side Proxy`/`Server-Side Proxy` = *stubs* generados por el compilador Slice de ICE; `Bridge` no se necesita (todo es Java) |

| D-22 | nginx solo balancea el tráfico HTTP/SSE hacia `servidor-aplicacion` (dashboard-web); no reemplaza a IceGrid | ICE es un protocolo binario propio: un reverse-proxy HTTP no lo enruta. Las réplicas de `receptor-datagramas` se reparten por IceGrid (`replica-group`, round-robin), no por nginx. El `balanceador-carga` del Deployment.pdf queda así: entrada única para los operadores/dashboard, no para la ingesta |
| D-23 | QAW propios del equipo (hora pico/corte masivo, crecimiento 800k→2M medidores, seguridad del mapa) reemplazan los QAW-1/2/3 genéricos de 09/12; se conserva un QAW-4 de Interoperabilidad/Modificabilidad porque la consigna lo exige aparte | Ver 12 §2 y 09; los 3 propios ya traen meta de negocio, estímulo y medida de respuesta con cifras concretas |

| D-24 | **Toda** corrida oficial de métricas (09), despliegue y prueba de monolito y distribuido se hace conectados por **ZeroTier** (VPN overlay) al computador del laboratorio de la universidad, que es la "máquina de pruebas" de RNF-07 y tiene el dataset (~47,3 GB) | No es solo por el tamaño del dataset: esa máquina ES el entorno de referencia (4 cores/8 hilos, 31 GB RAM, HDD) para la comparación justa monolito-vs-distribuido (RNF-01/RNF-07), así que ninguna métrica oficial sale de correr en el portátil de cada integrante. Implica: (a) PostgreSQL, IceGrid Registry y el dataset se montan/consultan contra esa máquina, nunca localhost, en toda corrida que vaya al informe; (b) la latencia y disponibilidad de la VPN ZeroTier son parte del entorno medido (se documentan en cada corrida igual que CPU/RAM); (c) los `docker-compose.yml`/descriptores IceGrid de 10 parametrizan el host por variable de entorno (IP de ZeroTier), nunca `localhost` hardcodeado; (d) correr algo en la máquina propia solo vale como ensayo de desarrollo (p. ej. con el sintético pequeño), nunca como dato para el informe |
| D-25 | Precisa D-24: **todo** el sistema bajo prueba (PostgreSQL, monolito o distribuido completo e IceGrid) y el simulador corren **dentro** del PC del laboratorio; ZeroTier + SSH solo sirven para llegar a esa máquina y operarla (`docker compose`, scripts, `nohup`) | Si la app corriera en un portátil contra la BD del laboratorio, la latencia de la VPN entraría en cada medición y no se compararía en el mismo hardware (RNF-01). Así los puertos de 10 siguen ligados a `127.0.0.1` (no se exponen a la VPN) y los servicios se encuentran por el DNS de Compose; las variables de host de D-24 (c) se mantienen para poder apuntar a otra máquina sin recompilar. Coherente con D-09 (simulador en la misma máquina). La latencia de ZeroTier deja de ser parte del entorno medido: solo se registra que la sesión SSH estaba activa |

## Supuestos a confirmar
Stack, repositorio privado (hoy es público), si los CSV pequeños pueden salir de la máquina 205m05, criterio de "continuo" (D-13), espacio en disco para cargar los históricos (D-14), qué es el grupo 5 (D-17), la granularidad del balance de referencia, y el diseño detallado de IceStorm con entrega persistente para criticos (D-20) — IceStorm no ofrece por defecto colas durables tan simples como RabbitMQ; se resuelve con el patrón Outbox/Inbox existente (D-18) haciendo la persistencia la responsable de la garantía, no el transporte.
