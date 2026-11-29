#!/usr/bin/env bash
# Crea (o actualiza la clave de) un usuario directo en la base, sin pasar por la API: hace
# falta para el primer ADMIN, porque todos los demas endpoints de usuarios ya exigen una
# sesion ADMIN (RF-31, D-32) y "el primer ADMIN lo crea un script" (comentario de
# db/init.sql). El hash lo calcula pgcrypto (crypt/gen_salt('bf')), no la aplicacion.
#
#   bash scripts/crear-usuario.sh despliegue/monolito admin "una-clave-larga" ADMIN
#   bash scripts/crear-usuario.sh despliegue/distribuido admin "una-clave-larga" ADMIN
source "$(dirname "$0")/comun.sh"

[[ $# -eq 4 ]] || fallo "uso: crear-usuario.sh <carpeta-despliegue> <nombre> <clave> <rol>"
DESPLIEGUE="$RAIZ/$1"
NOMBRE="$2"
CLAVE="$3"
ROL="$4"

docker compose --project-directory "$DESPLIEGUE" exec -T postgres \
    sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -v nombre="$1" -v clave="$2" -v rol="$3" -f -' \
    psql "$NOMBRE" "$CLAVE" "$ROL" <<'SQL'
INSERT INTO usuario (nombre, hash_clave, rol)
VALUES (:'nombre', crypt(:'clave', gen_salt('bf')), :'rol')
ON CONFLICT (nombre) DO UPDATE SET hash_clave = EXCLUDED.hash_clave, rol = EXCLUDED.rol,
    activo = TRUE, intentos_fallidos = 0, bloqueado_en = NULL;
SQL

ok "usuario '$NOMBRE' (rol $ROL) listo en $1"
