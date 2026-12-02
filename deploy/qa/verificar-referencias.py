#!/usr/bin/env python3
"""Verifica rutas de los registros de Feriados contra el QNAP antes del corte."""
import json
import subprocess
import sys
from pathlib import Path


def consulta(query):
    return subprocess.check_output([
        "docker", "exec", "-i", "-e", "MYSQL_PWD", "qa-mysql", "mysql", "-uroot", "-NB", "solicitudes",
    ], input=query, text=True).splitlines()


raiz = Path("/home/desarrollo/rrhh/documentos")
destino = Path(sys.argv[1])
referencias = [
    ("decreto", "SELECT id, HEX(documento_path) FROM decreto WHERE COALESCE(documento_path, '') <> ''", raiz),
    ("doc_templates", "SELECT id, HEX(doc_file) FROM doc_templates WHERE COALESCE(doc_file, '') <> ''",
     raiz / "templates"),
]
informe = {}
for tabla, query, base in referencias:
    faltantes = []
    rutas = {}
    filas = consulta(query)
    for fila in filas:
        identificador, hex_value = fila.split("\t")
        ruta = base / bytes.fromhex(hex_value).decode("utf-8")
        if ruta.is_relative_to(raiz) and ".." not in ruta.parts:
            relativa = ruta.relative_to(raiz)
            rutas.setdefault(str(relativa), []).append(identificador)
            if (destino / relativa).is_file():
                continue
        faltantes.append(identificador)
    informe[tabla] = {
        "referencias": len(filas),
        "faltantes": faltantes,
        "rutas_compartidas": [ids for ids in rutas.values() if len(ids) > 1],
    }
print(json.dumps(informe, indent=2))
if any(datos["faltantes"] for datos in informe.values()):
    sys.exit(1)
