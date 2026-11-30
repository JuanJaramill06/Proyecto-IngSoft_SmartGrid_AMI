#!/usr/bin/env bash
set -euo pipefail

DATOS=/app/datos-icegrid
mkdir -p "$DATOS/registro" "$DATOS/nodo" "$DATOS/storm" "$DATOS/salidas"

CONFIG="$DATOS/nodo.cfg"
cat > "$CONFIG" <<EOF
IceGrid.InstanceName=SmartGridIceGrid
Ice.Default.Locator=SmartGridIceGrid/Locator:tcp -h 0.0.0.0 -p ${ICEGRID_PUERTO_CLIENTE:-4061}
IceGrid.Node.CollocateRegistry=1
IceGrid.Node.Name=nodo1
IceGrid.Node.Output=$DATOS/salidas
IceGrid.Node.Endpoints=tcp -h 0.0.0.0
IceGrid.Node.Data=$DATOS/nodo
IceGrid.Registry.Client.Endpoints=tcp -h 0.0.0.0 -p ${ICEGRID_PUERTO_CLIENTE:-4061}
IceGrid.Registry.Server.Endpoints=tcp -h 0.0.0.0
IceGrid.Registry.Internal.Endpoints=tcp -h 0.0.0.0
IceGrid.Registry.Admin.Endpoints=tcp -h 0.0.0.0 -p ${ICEGRID_PUERTO_ADMIN:-4062}
IceGrid.Registry.LMDB.Path=$DATOS/registro
IceGrid.Registry.AdminPermissionsVerifier=SmartGridIceGrid/NullPermissionsVerifier
IceGridAdmin.Username=admin
IceGridAdmin.Password=admin
EOF

JAVA_BIN="$(command -v java)"
CLASSPATH="/app/app.jar:/app/lib/*"
HOST="${ICEGRID_HOST:-icegrid}"

echo "[entrypoint] arrancando icegridnode (registro colocado)"
icegridnode --Ice.Config="$CONFIG" &
NODO_PID=$!

cleanup() { kill "$NODO_PID" 2>/dev/null || true; wait "$NODO_PID" 2>/dev/null || true; }
trap cleanup TERM INT

echo "[entrypoint] esperando al registro de IceGrid"
for _ in $(seq 1 60); do
    if icegridadmin --Ice.Config="$CONFIG" -e "registry list" > /dev/null 2>&1; then
        break
    fi
    sleep 1
done

DESCRIPTOR=/descriptor/smartgrid.xml
ACCION=add
if icegridadmin --Ice.Config="$CONFIG" -e "application describe SmartGrid" > /dev/null 2>&1; then
    ACCION=update
fi
echo "[entrypoint] cargando la aplicacion SmartGrid ($ACCION)"
icegridadmin --Ice.Config="$CONFIG" -e \
    "application $ACCION \"$DESCRIPTOR\" java=\"$JAVA_BIN\" classpath=\"$CLASSPATH\" \
     storm.dir=\"$DATOS/storm\" host=\"$HOST\""

echo "[entrypoint] SmartGrid cargada; sirviendo"
wait "$NODO_PID"
