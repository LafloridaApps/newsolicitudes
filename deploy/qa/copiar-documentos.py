#!/usr/bin/env python3
"""Copia por SHA-256. Conserva las variantes con contenido distinto."""
import argparse
import hashlib
import json
import os
import shutil
import tempfile
from collections import Counter
from pathlib import Path


def sha256(path):
    with path.open("rb") as source:
        digest = hashlib.sha256()
        for block in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(block)
        return digest.hexdigest()


def copiar(origen, destino, hash_origen):
    destino.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(prefix=".copia-", dir=destino.parent, delete=False) as file:
        temporal = Path(file.name)
    try:
        shutil.copyfile(origen, temporal)
        if sha256(temporal) != hash_origen:
            raise IOError(f"Error de verificación para {origen}")
        if destino.exists():
            raise FileExistsError(destino)
        os.rename(temporal, destino)
        if sha256(destino) != hash_origen:
            raise IOError(f"Error de verificación para {destino}")
    finally:
        temporal.unlink(missing_ok=True)


def migrar(origen, destino, informe):
    conteo = Counter()
    for archivo in sorted(origen.rglob("*")):
        if archivo.is_symlink():
            raise ValueError(f"Enlace simbólico en el origen: {archivo}")
        if not archivo.is_file():
            continue
        relativa = archivo.relative_to(origen)
        esperado = sha256(archivo)
        objetivo = destino / relativa
        estado = "copiado"
        if objetivo.exists():
            if sha256(objetivo) == esperado:
                estado = "duplicado"
            else:
                objetivo = destino / ".conflictos" / esperado / relativa
                estado = "conflicto"
        if not objetivo.exists():
            copiar(archivo, objetivo, esperado)
        elif sha256(objetivo) != esperado:
            raise IOError(f"Destino inconsistente: {objetivo}")
        conteo[estado] += 1
        informe.write(json.dumps({
            "ruta": str(relativa), "destino": str(objetivo.relative_to(destino)),
            "sha256": esperado, "estado": estado,
        }, ensure_ascii=False) + "\n")
    return dict(conteo)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("origen", type=Path)
    parser.add_argument("destino", type=Path)
    args = parser.parse_args()
    import sys

    print(json.dumps(migrar(args.origen, args.destino, sys.stdout)), file=sys.stderr)
