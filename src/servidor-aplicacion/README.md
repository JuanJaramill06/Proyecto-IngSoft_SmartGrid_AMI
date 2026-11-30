# servidor-aplicacion

API HTTP, consola web y notificación en tiempo real del lado **distribuido**. Expone el mismo
contrato HTTP que `monolito-base` (RF-13), así que la consola `operacion.html` y los scripts
funcionan igual contra las dos implementaciones. La ingesta de datagramas **no** pasa por aquí:
en el distribuido el primer salto es ICE vía IceGrid hacia `receptor-datagramas` (D-26).

Se despliega detrás de nginx (`despliegue/distribuido`), que balancea el tráfico HTTP/SSE (D-22).

## Paquetes

| Paquete | Qué hace | Patrón |
|---|---|---|
| `web` | `ProxyProteccionApi`: exige sesión y permiso por rol en cada ruta protegida | Protection Proxy |
| `sesion` | Inicio y cierre de sesión con token, bloqueo tras intentos fallidos | |
| `alarmas` | Consultar, atender y normalizar alarmas; stream SSE a los operadores | Observer (`AlarmaSujeto`/`SesionOperadorSSE`), MVC |
| `panel` | Zonas asignadas, detalle de circuito, mapa y estado de la red | MVC |
| `usuarios` | Usuarios, roles y asignación de circuitos/zonas a operadores | |
| `catalogo` | Catálogo administrable de eventos | |
| `balance` | Lanza y consulta el balance mensual en `maestro-analitica` por ICE | Broker (IceGrid), Master-Worker |
| `carga` | Carga del listado de red y de históricos | |
| `lecturas`, `red`, `salud`, `configuracion` | Consulta de lecturas, topología en memoria, `/salud`, beans de persistencia e ICE | |

La consola está en `src/main/resources/static/operacion.html`.

## Pruebas

`mvn test -pl src/servidor-aplicacion -am`: controladores con `@WebMvcTest` y pruebas de
integración contra PostgreSQL embebido con el `db/init.sql` real.
