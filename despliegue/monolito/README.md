# Despliegue del monolito (spec 10)

Proyecto Compose `smartgrid_mono`: **PostgreSQL 16** y **el monolito base**, con los límites de recursos de la spec 10. Corre **dentro del PC del laboratorio** (D-25); desde los portátiles solo se entra por ZeroTier + SSH para operarlo.

```
PC del laboratorio (205m05, 4 núcleos / 8 hilos, 31 GB, HDD)
┌──────────────────────── smartgrid_mono ────────────────────────┐
│  monolito  (2,3 CPU / 5,6 GB)  ──JDBC──▶  postgres (1,5 CPU / 6 GB) │
│  127.0.0.1:18081                           127.0.0.1:15433          │
│                                            /datos  ← dataset (solo lectura)
└────────────────────────────────────────────────────────────────┘
```

## Requisitos

En el PC del laboratorio ya están: Docker 29 con Compose v5, y las imágenes `postgres:16-alpine`, `eclipse-temurin:17-jre-alpine` y `maven:3.9.6-eclipse-temurin-17-alpine`. **No hace falta sudo** (RNF-12): la cuenta `swarch` está en el grupo `docker`.

El dataset está en `/home/swarch/ingesoft_iv_proyecto_final_datos/dataset_anual_completo`. Esa carpeta se puede escribir con la cuenta compartida, así que **nunca se escribe ahí**: Compose la monta en **solo lectura**.

## Primera vez

```bash
ssh swarch@10.147.20.65            # por ZeroTier (si el primer intento da timeout, repetir)
cd ~/Juliana_Jaramillo/smartgrid   # o donde esté el repositorio

cd despliegue/monolito
cp .env.ejemplo .env
sed -i "s/^SMARTGRID_DB_PASSWORD=$/SMARTGRID_DB_PASSWORD=$(openssl rand -hex 16)/" .env
# Clave de dispositivo para medidores (spec 08, RNF-02): sin ella, ProxyProteccionIngesta
# rechaza con 401 todo POST /api/datagramas y /api/eventos de un Smart Meter.
sed -i "s/^SMARTGRID_CLAVE_MEDIDORES=$/SMARTGRID_CLAVE_MEDIDORES=$(openssl rand -hex 16)/" .env
chmod 600 .env                     # la clave no se comparte ni se sube (RNF-02)
cd ../..

bash scripts/monolito/arrancar.sh     # construye la imagen y espera a que todo esté sano
bash scripts/monolito/cargar-red.sh   # listado de red + eventos de cuadrillas del dataset
bash scripts/monolito/humo.sh         # 10 comprobaciones de punta a punta

# Primer ADMIN (RF-31/D-32): todos los endpoints de /api/usuarios, /api/alarmas y
# /api/balance ya exigen sesión (ProxyProteccionApi); sin un ADMIN no se puede entrar por la
# API, así que el primero se crea directo en la base, no por HTTP. Anote la clave: no se
# vuelve a mostrar.
clave_admin="$(openssl rand -hex 16)"; echo "clave de admin: $clave_admin"
bash scripts/crear-usuario.sh despliegue/monolito admin "$clave_admin" ADMIN
```

Resultado esperado (medido el 28-nov-2026):

| Paso | Resultado |
|---|---|
| `arrancar.sh` | `postgres` y `monolito` sanos en ~26 s la primera vez (AC-10-1 pide < 3 min); ~2 min si hay que compilar la imagen desde cero |
| `cargar-red.sh` | 4 circuitos, 80 transformadores, 720 medidores (80 macros); 7 de 7 reportes de cuadrilla |
| `humo.sh` | `prueba de humo: 10 de 10 pasan` |

## Operación diaria

| Script | Para qué |
|---|---|
| `bash scripts/monolito/arrancar.sh` | Levantar (o reconstruir tras un cambio de código). No arranca si `smartgrid_dist` está corriendo (RNF-01). |
| `bash scripts/monolito/cargar-red.sh` | Cargar o recargar el listado de red. Es idempotente y reinicia el monolito para que tome la topología. |
| `bash scripts/monolito/humo.sh` | Verificar que todo funciona; antes de cada corrida de métricas. Si algo falla, termina con código ≠ 0. |
| `bash scripts/monolito/estado.sh` | Contenedores, `/salud`, consumo frente a los límites (AC-10-2) y **carga de la máquina**. |
| `bash scripts/monolito/parar.sh` | Detener conservando la base. `--borrar-datos` borra la base y pide escribir `BORRAR`. |

Para procesos largos (cargas o corridas que duran más que la sesión SSH) se usa `nohup`, porque no hay tmux (RNF-12):

```bash
nohup bash scripts/monolito/cargar-red.sh > carga.log 2>&1 &
```

## Ver la consola desde el portátil

Los puertos están ligados a `127.0.0.1` del PC del laboratorio (D-25), así que se abre un túnel SSH:

```bash
ssh -N -L 18081:127.0.0.1:18081 swarch@10.147.20.65
```

Con el túnel abierto: `http://localhost:18081/operacion.html` (inicio de sesión, zonas, mapa y alarmas en vivo), y `http://localhost:18081/salud` el estado.

## Lo que hay que saber de esta máquina

- **El puerto 15432 lo usa otro equipo.** El monolito usa el 15433. Si alguno de los puertos se ocupa, se cambia en `.env` con `SMARTGRID_DB_PUERTO_HOST` y `SMARTGRID_MONOLITO_PUERTO_HOST`.
- **La máquina es compartida** y a veces tiene carga ~10 sobre 8 hilos por otros equipos. Antes de medir:
  - correr `estado.sh` y anotar la carga junto a los resultados (spec 09);
  - medir con la carga de 1 y 5 minutos por debajo de ~1,5.
- **Los timestamps se validan contra la hora actual:** un datagrama más de 5 minutos en el futuro se rechaza (spec 01). Las pruebas manuales tienen que usar `date -u`.
- **`db/postgresql.conf` se aplica entero**, incluido `effective_io_concurrency = 2`, que solo es válido en Linux. Se comprueba con:
  ```bash
  docker compose --project-directory despliegue/monolito exec postgres \
      sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "SHOW effective_io_concurrency"'
  ```
- **Los scripts tienen que tener fin de línea LF** (`.gitattributes` lo asegura). Con CRLF, bash falla con `$'\r': command not found`.

## Recursos (spec 10, RNF-01)

| Servicio | CPU | RAM | Por qué |
|---|---|---|---|
| `postgres` | 1,5 | 6 GB | Igual que en el distribuido. |
| `monolito` | 2,3 | 5,6 GB | La suma de receptor, consumidor, servidor-aplicación, IceGrid y nginx del distribuido, en un solo proceso. La JVM usa como máximo el 75 % (heap de ~4,2 GB). |
| simulador | 0,6 | 1 GB | Se agrega cuando el simulador tenga su imagen. |

Son **límites, no reservas** (D-11). `estado.sh` los compara con el consumo real.

## Si algo falla

| Síntoma | Causa probable | Qué hacer |
|---|---|---|
| `falta SMARTGRID_DB_PASSWORD en .env` | No hay `.env` o la clave está vacía | Ver "Primera vez". |
| `/salud` da 503 con `"red":"SIN_CARGAR"` | La base no responde | `docker compose --project-directory despliegue/monolito logs postgres` |
| Todo datagrama da `transformer_id no existe` | No se cargó el listado de red | `bash scripts/monolito/cargar-red.sh` |
| `port is already allocated` | Otro equipo usa el puerto | Cambiarlo en `.env` (ver arriba). |
| `init.sql` no se ejecutó tras cambiar el esquema | Solo corre al crear el volumen | `bash scripts/monolito/parar.sh --borrar-datos` y arrancar de nuevo. |
