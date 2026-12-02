#!/usr/bin/env python3
"""Convierte el listado de estaciones exportado del portal AQUARIUS del Canal de
Panamá (List -> Page Actions -> Export Grid -> To CSV) en el catálogo
src/main/resources/catalogo/estaciones-caudal.json.

Uso:
    python3 scripts/importar_estaciones_aquarius.py listado.csv \
        [--dataset-plantilla "Discharge.Telemetria@{id}"] [--salida RUTA]

- Reconoce las columnas por nombre (Identifier, Name, Latitude, Longitude,
  Data Set...), en inglés o español.
- Si el CSV no trae el identificador del conjunto de datos, se arma con
  --dataset-plantilla ({id} se reemplaza por el código de la estación).
- Conserva urlExportacion y reachIds de las estaciones que ya estaban en el
  catálogo, para no perder asociaciones hechas a mano.
"""
import argparse
import csv
import json
import sys
from pathlib import Path

SALIDA = Path(__file__).resolve().parent.parent / "src/main/resources/catalogo/estaciones-caudal.json"

COLUMNAS = {
    "identificador": ["location identifier", "identifier", "identificador", "código", "codigo", "code", "id"],
    "nombre": ["location name", "name", "nombre", "location", "ubicación", "ubicacion"],
    "latitud": ["latitude", "latitud", "lat"],
    "longitud": ["longitude", "longitud", "lon", "lng", "long"],
    "dataSet": ["data set identifier", "data set", "dataset", "conjunto de datos"],
}


def buscar_columna(encabezado, opciones):
    normal = [h.strip().lower() for h in encabezado]
    for opcion in opciones:
        for i, h in enumerate(normal):
            if h == opcion:
                return i
    for opcion in opciones:
        for i, h in enumerate(normal):
            if h.startswith(opcion):
                return i
    return None


def numero(texto):
    try:
        return float(str(texto).strip())
    except (TypeError, ValueError):
        return None


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("csv", help="CSV exportado del portal")
    p.add_argument("--dataset-plantilla", default=None,
                   help='p. ej. "Discharge.Telemetria@{id}" si el CSV no trae la columna Data Set')
    p.add_argument("--salida", default=str(SALIDA))
    args = p.parse_args()

    with open(args.csv, newline="", encoding="utf-8-sig") as f:
        filas = [r for r in csv.reader(f) if r and not r[0].lstrip().startswith("#")]
    if not filas:
        sys.exit("El CSV está vacío.")
    encabezado, datos = filas[0], filas[1:]
    idx = {campo: buscar_columna(encabezado, ops) for campo, ops in COLUMNAS.items()}
    if idx["identificador"] is None:
        sys.exit(f"No se encontró la columna del identificador. Encabezado: {encabezado}")

    salida = Path(args.salida)
    previas = {}
    if salida.exists():
        for e in json.loads(salida.read_text(encoding="utf-8") or "[]"):
            previas[e.get("identificador")] = e

    def valor(fila, campo):
        i = idx[campo]
        return fila[i].strip() if i is not None and i < len(fila) and fila[i].strip() else None

    estaciones = {}
    for fila in datos:
        ident = valor(fila, "identificador")
        if not ident:
            continue
        previa = previas.get(ident, {})
        data_set = valor(fila, "dataSet") or previa.get("dataSet")
        if not data_set and args.dataset_plantilla:
            data_set = args.dataset_plantilla.replace("{id}", ident)
        estaciones[ident] = {
            "identificador": ident,
            "nombre": valor(fila, "nombre") or previa.get("nombre") or ident,
            "latitud": numero(valor(fila, "latitud")) if valor(fila, "latitud") else previa.get("latitud"),
            "longitud": numero(valor(fila, "longitud")) if valor(fila, "longitud") else previa.get("longitud"),
            "dataSet": data_set,
            "urlExportacion": previa.get("urlExportacion"),
            "reachIds": previa.get("reachIds") or [],
        }
    for ident, previa in previas.items():
        estaciones.setdefault(ident, previa)

    lista = sorted(estaciones.values(), key=lambda e: e["identificador"])
    salida.write_text(json.dumps(lista, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    sin_coord = sum(1 for e in lista if e["latitud"] is None or e["longitud"] is None)
    sin_ds = sum(1 for e in lista if not e["dataSet"] and not e["urlExportacion"])
    print(f"{len(lista)} estaciones guardadas en {salida}.")
    if sin_coord:
        print(f"Aviso: {sin_coord} sin coordenadas (solo se usarán si se asocian por reachIds).")
    if sin_ds:
        print(f"Aviso: {sin_ds} sin dataSet ni urlExportacion; el backend las ignorará.")


if __name__ == "__main__":
    main()
