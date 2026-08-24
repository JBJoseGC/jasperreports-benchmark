#!/usr/bin/env bash
#
# Ejecuta el benchmark contra los dos modos y muestra la comparacion.
# Requiere que "docker compose up" este corriendo.
#
set -euo pipefail

ITERACIONES="${1:-20}"
RAPIDO="http://localhost:8083"
LEGACY="http://localhost:8084"

echo "Esperando a que ambos servicios respondan..."
for url in "$RAPIDO" "$LEGACY"; do
  until curl -sf "$url/actuator/health" > /dev/null 2>&1; do
    sleep 3
  done
done

echo
echo "==================================================================="
echo " MODO LEGACY  -- compila la plantilla en cada solicitud"
echo "==================================================================="
curl -s -X POST "$LEGACY/api/reportes/benchmark/ventas_detallado?iteraciones=$ITERACIONES" \
  | python3 -m json.tool

echo
echo "==================================================================="
echo " MODO PRECOMPILADO -- compila una sola vez al arrancar"
echo "==================================================================="
curl -s -X POST "$RAPIDO/api/reportes/benchmark/ventas_detallado?iteraciones=$ITERACIONES" \
  | python3 -m json.tool

echo
echo "Compara el campo total.medianaMs de ambos bloques."
