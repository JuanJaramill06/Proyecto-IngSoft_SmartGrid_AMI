# Despliegue del distribuido (spec 10)

Proyecto Compose `smartgrid_dist`: **PostgreSQL 16**, **IceGrid** (Registry + receptor + consumidor + IceStorm + maestro-analitica + 3 workers, todos activados por un solo `icegridnode`), **servidor-aplicacion** y **nginx**. Corre **dentro del PC del laboratorio** (D-25); desde los portátiles solo se entra por ZeroTier + SSH para operarlo.

```
PC del laboratorio (205m05, 4 núcleos / 8 hilos, 31 GB, HDD)
┌─────────────────────────────── smartgrid_dist ───────────────────────────────┐
│  nginx (0,2 CPU/128 MB)                                                       │
│  127.0.0.1:18080                                                              │
│     │ HTTP/SSE                                                                │
│     ▼                                                                         │
│  servidor-aplicacion (0,3 CPU/1 GB)  ──ICE (Broker)──▶  icegrid (2,0 CPU/5 GB) │
│                                                          Registry+receptor+    │
│                                                          consumidor+IceStorm+  │
│                                                          maestro+3 workers     │
│     │ JDBC                                                  │ JDBC            │
│     └──────────────────────────▶  postgres (1,5 CPU/6 GB)  ◀┘                 │
│                                    127.0.0.1:15432                            │
│                                    /datos ← dataset (solo lectura)            │
└────────────────────────────────────────────────────────────────────────────┘
```

Ver D-20/D-21/D-26 (`docs/decisiones.md`) para por qué todo lo de IceGrid queda en un solo contenedor en vez de uno por componente, y **D-29 para el riesgo sin verificar** de la instalación de ZeroC Ice en esa imagen (no se pudo construir el Dockerfile en la sesión que lo escribió: no había Docker disponible).

## Requisitos

Los mismos del monolito (ver `despliegue/monolito/README.md`: Docker 29 + Compose v5, sin sudo, dataset en `/home/swarch/...`) **más**: la primera vez que se construya `smartgrid/icegrid-node`, Docker necesita salida a internet para instalar el runtime de ZeroC Ice vía APT (`src/arquitectura-distribuida/Dockerfile`). Si el PC del laboratorio no tiene salida a internet, hay que adaptar ese Dockerfile para instalar los `.deb` de ZeroC desde un paquete ya descargado.

## Primera vez

```bash
ssh swarch@10.147.20.65
cd ~/Juliana_Jaramillo/smartgrid

cd despliegue/distribuido
cp .env.ejemplo .env
sed -i "s/^SMARTGRID_DB_PASSWORD=$/SMARTGRID_DB_PASSWORD=$(openssl rand -hex 16)/" .env
chmod 600 .env
cd ../..

bash scripts/distribuido/arrancar.sh     # construye las imagenes y espera a que todo este sano
bash scripts/distribuido/cargar-red.sh   # listado de red del dataset
bash scripts/distribuido/humo.sh         # lo que se puede probar por HTTP (salud, SSE, balance)

# Primer ADMIN (RF-31/D-32): todos los endpoints de /api/usuarios, /api/alarmas y
# /api/balance ya exigen sesión (ProxyProteccionApi); sin un ADMIN no se puede entrar por la
# API, así que el primero se crea directo en la base, no por HTTP. Anote la clave.
clave_admin="$(openssl rand -hex 16)"; echo "clave de admin: $clave_admin"
bash scripts/crear-usuario.sh despliegue/distribuido admin "$clave_admin" ADMIN
```

La primera construcción de la imagen `icegrid` tarda más que la del monolito (instala el runtime de ZeroC Ice por APT, no solo Maven); las siguientes reusan la cache de Docker.

## Operación diaria

| Script | Para qué |
|---|---|
| `bash scripts/distribuido/arrancar.sh` | Levantar (o reconstruir tras un cambio de código). No arranca si `smartgrid_mono` está corriendo (RNF-01). |
| `bash scripts/distribuido/cargar-red.sh` | Cargar o recargar el listado de red por el endpoint de `servidor-aplicacion` (no hace falta reiniciar, RF-33). |
| `bash scripts/distribuido/humo.sh` | Verificar salud, SSE y balance por HTTP. **No** prueba la ingesta real por ICE (D-26): eso necesita el simulador o `IceGridReceptorTest`/`EmisorConfiableTest`. |
| `bash scripts/distribuido/estado.sh` | Contenedores, `/salud`, consumo frente a los límites (AC-10-2) y carga de la máquina. |
| `bash scripts/distribuido/parar.sh` | Detener conservando la base y el registro de IceGrid. `--borrar-datos` borra todo y pide escribir `BORRAR`. |

## Ver la consola y operar IceGrid desde el portátil

```bash
ssh -N -L 18080:127.0.0.1:18080 -L 14061:127.0.0.1:14061 swarch@10.147.20.65
```

Con el túnel abierto: `http://localhost:18080/operacion.html` (inicio de sesión, zonas, mapa y alarmas en vivo). Para `icegridadmin` contra el registro remoto (p. ej. para ver qué servidores están activos):

```bash
icegridadmin --Ice.Default.Locator="SmartGridIceGrid/Locator:tcp -h 127.0.0.1 -p 14061" \
    -u admin -p admin -e "server list"
```

## Puertos (spec 10)

| Servicio | Puerto en el host (127.0.0.1) |
|---|---|
| nginx (API/UI) | 18080 |
| IceGrid Registry (cliente) | 14061 |
| PostgreSQL | 15432 |

## Recursos (spec 10, RNF-01)

| Servicio | CPU | RAM | Por qué |
|---|---|---|---|
| `postgres` | 1,5 | 6 GB | Igual que el monolito. |
| `icegrid` | 2,0 | 5 GB | Registry + receptor + consumidor + IceStorm + maestro-analitica + 3 workers, procesos hijos de un solo `icegridnode`; límite = el mayor entre la fase de ingesta y la de análisis anual (no coinciden en el tiempo). Ver D-29. |
| `servidor-aplicacion` | 0,3 | 1 GB | API/SSE/UI y cliente ICE hacia `maestro-analitica`. |
| `nginx` | 0,2 | 128 MB | Solo balancea HTTP/SSE (D-22). |
| simulador | 0,6 | 1 GB | Se agrega cuando el simulador tenga su propia imagen (igual que en el monolito). |

Son **límites, no reservas** (D-11). `estado.sh` los compara con el consumo real.

## Si algo falla

| Síntoma | Causa probable | Qué hacer |
|---|---|---|
| `falta SMARTGRID_DB_PASSWORD en .env` | No hay `.env` o la clave está vacía | Ver "Primera vez". |
| El build de `icegrid` falla instalando paquetes de ZeroC | El repositorio/paquete APT de `src/arquitectura-distribuida/Dockerfile` cambió o no coincide con la versión de Ubuntu de la imagen | Revisar https://zeroc.com/en/ice/downloads y corregir el Dockerfile (D-29: riesgo ya documentado, no se pudo probar el build en la sesión que lo escribió). |
| `icegrid` no queda "healthy" | El registro de IceGrid no respondió a tiempo, o `icegridadmin` no pudo cargar `smartgrid.xml` | `docker compose --project-directory despliegue/distribuido logs icegrid` |
| `/salud` da 503 con `"red":"SIN_CARGAR"` | La base no responde o el listado de red no se cargó | `bash scripts/distribuido/cargar-red.sh` |
| `servidor-aplicacion` no encuentra a `maestro-analitica` | `icegrid` no terminó de cargar la aplicación SmartGrid, o `SMARTGRID_ICE_LOCATOR` no apunta al host correcto | Esperar a que `icegrid` esté "healthy"; revisar `SMARTGRID_ICE_LOCATOR` en el compose (debe ser `tcp -h icegrid -p 4061`, nunca `127.0.0.1` entre contenedores). |
| `port is already allocated` | Otro equipo usa el puerto, o el monolito sigue arriba | Cambiarlo en `.env`, o `bash scripts/monolito/parar.sh` si el monolito estaba corriendo. |
