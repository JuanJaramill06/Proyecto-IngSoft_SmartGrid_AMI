# 08 – Aplicación (API REST, SSE, UI) – cubre los CUC

Misma API en monolito y distribuido (RF-13). UI web simple servida por el servidor-aplicacion.

## Prioridades dentro de esta especificación
- **P0:** iniciar/cerrar sesión, ingesta (`/api/datagramas`, `/api/eventos`), alarmas + SSE + atender, catálogo de eventos, ejecutar y ver balance, carga de listado y de históricos (puede ser por CLI), `/salud`.
- **P1 (se corta el sábado 5 PM si no está):** CRUD de usuarios/roles/permisos, asignación de zonas, panel por zona, detalle de circuito y mapa.

## Roles
ADMIN, OPERADOR, ANALISTA (los actores Usuario del CUC). Dispositivos (medidores, macromedidores, terminales de campo, técnicos de cuadrilla) se autentican con una clave de dispositivo por tipo, configurada por variable de entorno. Acceso por rol o clave en cada endpoint (401/403).

## Endpoints
| Método y ruta | Rol | CUC |
|---|---|---|
| POST /api/auth/login | todos | Iniciar sesión |
| POST /api/auth/logout | todos | Cerrar sesión |
| POST /api/datagramas | clave de dispositivo | Transmitir telemetría y Registrar evento |
| GET /api/alarmas?estado= | OPERADOR | Consultar alarmas |
| GET /api/alarmas/stream (SSE) | OPERADOR | Recibir alarmas en tiempo real |
| PATCH /api/alarmas/{id} | OPERADOR | Atender alarma |
| GET/POST/PUT /api/usuarios, /api/roles, /api/permisos | ADMIN | Administrar roles, usuarios y permisos |
| POST /api/admin/carga/listado-red | ADMIN | Cargar listado red |
| POST /api/admin/carga/historicos (+ GET estado) | ADMIN | Cargar históricos |
| PUT /api/asignaciones (usuario, circuito, zona) | ADMIN | Asignar circuitos y zonas |
| GET /api/asignaciones/mia | OPERADOR | Consultar asignación de zona |
| GET /api/circuitos/{id} | OPERADOR | Consultar detalle circuito (extiende Visualizar zonas asignadas) |
| GET /api/zonas/asignadas | OPERADOR | Visualizar zonas asignadas (puntos: circuito seleccionado, alarma seleccionada) |
| GET /api/transformadores/{id}/lecturas | ANALISTA | Consultar transformadores y lecturas del piloto |
| GET/POST/PUT /api/catalogo-eventos | ADMIN | Administrar lista de eventos |
| POST /api/eventos | clave de dispositivo (terminal/cuadrilla) | Registrar evento de campo o de cuadrilla (se carga también `eventos_cuadrillas.csv`) |
| POST /api/balance/ejecutar | ANALISTA | Ejecutar análisis anual |
| GET /api/balance/resultados | ANALISTA | Ver resultados y ALTO_RIESGO |
| GET /api/mapa/transformadores | OPERADOR | Visualizar estado de la red (punto de extensión: vista del mapa) |
| GET /api/estado?zona= (+SSE) | OPERADOR | Estado en tiempo real de circuitos y transformadores por zona asignada |
| GET /salud | público | Salud |

## Requisitos
- RF-31 Contraseñas con hash (BCrypt); sesión con token.
- RF-32 Mapa: transformadores con coordenadas coloreados por clase y alarmas activas.
- RF-33 Cambios en el catálogo de eventos se aplican sin reiniciar.
- RF-34 Los eventos de cuadrillas se cargan desde `eventos_cuadrillas.csv` a `evento` con origen CUADRILLA.

- RF-35b Panel por zona: el operador ve solo los circuitos de su `asignacion_zona`; estado = normal / alerta / crítico, actualizado al llegar datagramas y alarmas.
- RF-35c (P2, no recomendada) API externa de solo lectura. QAW-4 se cubre con el contrato JSON/HTTP, MVC y la lista de eventos administrable (ver 13 §3-4).

- RF-35d Si se implementa RF-35c, agregar el caso de uso al CUC (D-16). Por defecto no se implementa.
- RF-35f Estructura MVC y Observer según 13 §2-3.
- RF-35e Los permisos de `rol_permiso` se verifican en cada endpoint (Proxy de seguridad).

## AC
- AC-08-1 Cada endpoint rechaza roles no autorizados (matriz probada).
- AC-08-2 Un operador ve una alarma crítica en la UI ≤ objetivo de 09 desde el envío.
- AC-08-3 Todos los CUC de 11-trazabilidad tienen al menos una prueba que los recorre.
