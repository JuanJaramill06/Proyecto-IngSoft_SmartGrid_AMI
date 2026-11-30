# Guion de la demostración en vivo (RF-44, consigna §4)

La consigna pide ejecutar en vivo **las dos implementaciones**, mostrando la recepción de
datagramas desde el simulador y el análisis del año. Todo corre en el PC del laboratorio
(D-25); desde el portátil solo se abre un túnel y el navegador.

Las dos implementaciones **no corren a la vez** (comparten la máquina y los scripts lo impiden):
primero una, después la otra. Cambiar tarda ~1-2 min.

## 0. Antes de la sustentación (10 min antes)

```bash
ssh swarch@10.147.20.65
cd ~/Juliana_Jaramillo/smartgrid
cat /proc/loadavg                          # si otro equipo esta midiendo, avisar
export SMARTGRID_DEMO_CLAVE='<clave-que-elijan>'
bash scripts/verificar-demo.sh distribuido # o monolito, el que este arriba: 10/10 "ok"
```

`verificar-demo.sh` deja listos `operador-demo` y `admin-demo` (clave de `SMARTGRID_DEMO_CLAVE`,
el operador con los 4 circuitos) y prueba el flujo completo: links, sesión, zonas, mapa, un
crítico real hasta la pantalla y atender/normalizar. Si algo sale `FALLA`, se ve antes de
presentar.

En **otra terminal del portátil**, el túnel (dejarlo abierto):

```bash
ssh -N -L 18081:127.0.0.1:18081 -L 18080:127.0.0.1:18080 swarch@10.147.20.65
```

## 1. Distribuido (arquitectura refinada)

Si está arriba el monolito: `bash scripts/monolito/parar.sh && bash scripts/distribuido/arrancar.sh`.

1. Navegador: `http://localhost:18080/operacion.html` → entrar como `operador-demo`.
   Se ven los 4 circuitos, el detalle de cada uno y el mapa de los 80 transformadores.
2. Terminal del laboratorio, datagramas en tiempo real **por ICE vía IceGrid** (Broker):
   ```bash
   bash scripts/distribuido/simular.sh --tasa 24 --duracion 60 --medidores 640 --macros 80 --pct-criticos 0.02
   ```
   En la consola aparecen las alarmas **en vivo** (Observer/SSE) y el mapa marca los transformadores
   con alarma. Atender una y luego "Normalizar" (R15: NUEVA → ATENDIDA → NORMALIZADA).
3. Patrones a señalar mientras corre: Broker (IceGrid localiza `receptor-datagramas` por identidad),
   Asynchronous Queuing (IceStorm), Reliable Messaging (outbox/inbox: los críticos quedan
   CONFIRMADOS), Thread Pool + Producer-Consumer, Master-Worker (balance).
4. Tolerancia a fallos (opcional, AC-07-2): apagar un consumidor 10 s mientras corre el simulador
   y mostrar que ningún crítico se pierde:
   ```bash
   docker exec smartgrid_dist-icegrid-1 icegridadmin --Ice.Config=/app/datos-icegrid/nodo.cfg -e "server stop consumidor-0"
   ```
   (vuelve solo; o `-e "server start consumidor-0"`).
5. Análisis del año (marzo ya está cargado en la base): como `analista`, o con
   `bash scripts/metricas/e6.sh distribuido 3` (~6 min). Resultado: 80 transformadores, los de
   ALTO_RIESGO coinciden con la referencia de los profesores.

## 2. Monolito (línea base)

```bash
bash scripts/distribuido/parar.sh && bash scripts/monolito/arrancar.sh
bash scripts/verificar-demo.sh monolito
```

1. Navegador: `http://localhost:18081/operacion.html` → `operador-demo`. Misma pantalla (misma API, RF-13).
2. Mismo simulador por HTTP:
   ```bash
   set -a; source despliegue/monolito/.env; set +a
   java -jar src/simulador-ami/target/simulador-ami-1.0.0-ejecutable.jar --destino http://127.0.0.1:18081 \
       --tasa 24 --duracion 60 --medidores 640 --macros 80 --pct-criticos 0.02
   ```
3. Análisis: `bash scripts/metricas/e6.sh monolito 3` (~2 min).

## 3. Resultados (sección 5 del informe)

`docs/resultados/resumen.csv` y `docs/resultados/<despliegue>/<escenario>/`. Los números
clave para defender: en ráfaga el monolito baja a ~30 dg/s con p99 de ~38 s y pierde el 0,7 %;
el distribuido sostiene ~840-1.145 dg/s sin perder nada; con un consumidor caído, 0 críticos
perdidos o duplicados. En el balance mensual el monolito es más rápido (126 s vs 339 s) porque
el Master-Worker no reparte la lectura del disco (D-27). Cada corrida declara la carga del PC.

## Si algo falla en vivo

| Síntoma | Qué hacer |
|---|---|
| `ssh` da timeout | ZeroTier: reintentar; revisar que ZeroTier esté conectado en el portátil |
| La página no carga | El túnel se cayó: volver a abrirlo |
| Error 502 justo después de arrancar o reiniciar el distribuido | `servidor-aplicacion` aún no acepta conexiones: esperar ~30 s y recargar |
| La consola no muestra "en vivo" | Recargar la página (vuelve a suscribirse) |
| Un contenedor no está `healthy` | `bash scripts/distribuido/estado.sh` / `docker logs <contenedor>`; los contenedores se reinician solos (`unless-stopped`) |
| El simulador del distribuido da todo con código 0 | Se corrió fuera de la red de Docker: usar `scripts/distribuido/simular.sh` |
