#!/usr/bin/env python3
"""Actualiza exclusivamente el servicio de backend de Feriados en QA."""
import json
import os
import sys
from pathlib import Path


def bind(source, target, propagation=None):
    options = {"create_host_path": False}
    if propagation:
        options["propagation"] = propagation
    return {"type": "bind", "source": source, "target": target, "bind": options}


path, staged, image = sys.argv[1:]
data = json.loads(Path(path).read_text())
service = data["services"]["new-solicitudes-container"]
old_root = "/home/desarrollo/rrhh/documentos"
parent = "/home/desarrollo/rrhh"
queue = "/var/lib/feriados/cola"
targets = {old_root, parent, queue}
mounts = service.get("volumes", [])
service["volumes"] = [
    mount for mount in mounts
    if (mount["target"] if isinstance(mount, dict) else mount.split(":")[1]) not in targets
]
service["volumes"].extend([
    bind("/opt/qa-replica/feriados-storage", parent, "rslave"),
    bind("/opt/qa-replica/feriados-cola", queue),
])
environment = service.get("environment", {})
if isinstance(environment, list):
    environment = dict(item.split("=", 1) if "=" in item else (item, None) for item in environment)
environment.update({
    "DOC_CONTINGENCIA_HABILITADA": "true",
    "DOC_CONTINGENCIA_RAIZ": old_root,
    "DOC_CONTINGENCIA_COLA": queue,
})
environment.setdefault("DOC_CONTINGENCIA_MAX_BYTES", "1073741824")
environment.setdefault("DOC_CONTINGENCIA_RESERVA_BYTES", "1073741824")
environment.setdefault("DOC_CONTINGENCIA_INTERVALO_MS", "30000")
service["environment"] = environment
service["image"] = image
os.umask(0o077)
Path(staged).write_text(json.dumps(data, indent=2) + "\n")
