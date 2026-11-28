#!/usr/bin/env bash
# Regenera el codigo Java del contrato ICE (src/arquitectura-distribuida/src/main/slice)
# en src/arquitectura-distribuida/src/main/java-generado. Correr despues de cambiar un .ice.
#
#   bash scripts/ice/generar-slice.sh
#
# Necesita slice2java 3.7 (en Windows viene con ZeroC Ice 3.7; en el PC del laboratorio
# esta en /usr/bin). El codigo generado se versiona porque la imagen Docker de compilacion
# no trae slice2java.
set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
MODULO="$RAIZ/src/arquitectura-distribuida"
SALIDA="$MODULO/src/main/java-generado"

SLICE2JAVA="$(command -v slice2java || true)"
if [[ -z "$SLICE2JAVA" ]]; then
    for candidato in "/c/Program Files/ZeroC/Ice-3.7."*/bin/slice2java.exe; do
        [[ -x "$candidato" ]] && SLICE2JAVA="$candidato"
    done
fi
[[ -n "$SLICE2JAVA" ]] || { echo "error: no se encontro slice2java (instale ZeroC Ice 3.7)" >&2; exit 1; }

version="$("$SLICE2JAVA" --version 2>&1 | tr -d '\r')"
[[ "$version" == 3.7.* ]] || { echo "error: se necesita slice2java 3.7.x y esta es $version" >&2; exit 1; }

echo "==> slice2java $version -> $SALIDA"
rm -rf "$SALIDA"
mkdir -p "$SALIDA"
# Rutas relativas a la raiz: funcionan igual en Git Bash (Windows) y en Linux.
cd "$RAIZ"
"$SLICE2JAVA" --output-dir src/arquitectura-distribuida/src/main/java-generado \
    src/arquitectura-distribuida/src/main/slice/*.ice
echo " ok $(find "$SALIDA" -name '*.java' | wc -l) archivos generados"
