#!/usr/bin/env python3
"""Activa App Feriados con QNAP y conserva el contenedor anterior."""
import copy
import fcntl
import importlib.util
import json
import os
import re
import socket
import subprocess
import sys
from pathlib import Path

import release_runtime as runtime

HERE = Path(__file__).resolve().parent
ROOT = Path("/home/desarrollo/Documentos/rrhh")
QNAP = Path("/mnt/permisos-fac/app-feriados/produccion/rrhh")
QUEUE = Path("/var/lib/feriados/cola")
BACKUP = HERE / "before"


def mysql(config, sql):
    settings = runtime.environment(config)
    return subprocess.check_output(
        ["mysql", "--connect-timeout=6", "-h", settings["HOST"], "-u", settings["DB_USER"],
         "-NB", settings["DB"]], input=sql, text=True,
        env={**os.environ, "MYSQL_PWD": settings["DB_PASSWORD"]},
    ).strip()


def verify_mount():
    found = runtime.run("findmnt", "-rn", "-T", str(QNAP), "-o", "FSTYPE").decode().strip()
    if found != "cifs":
        raise RuntimeError("El punto de destino no está en el QNAP")


def verify_references(original, destination, report):
    settings = runtime.environment(original)
    outcome = {}
    for name, column, base in [
        ("decreto", "documento_path", ROOT),
        ("doc_templates", "doc_file", Path(settings["RUTA_TEMPLATES"])),
    ]:
        rows = mysql(original, f"SELECT id, HEX({column}) FROM {name} WHERE COALESCE({column}, '') <> '';")
        counts = {}
        missing = []
        for row in rows.splitlines():
            key, encoded = row.split("\t")
            path = base / bytes.fromhex(encoded).decode()
            if not path.is_relative_to(ROOT) or ".." in path.parts or not (destination / path.relative_to(ROOT)).is_file():
                missing.append(int(key))
                continue
            relative = str(path.relative_to(ROOT))
            counts.setdefault(relative, []).append(int(key))
        outcome[name] = {"referencias": len(rows.splitlines()), "faltantes": missing,
                         "ambiguas": [ids for ids in counts.values() if len(ids) > 1]}
    runtime.save_json(report, outcome)
    print(json.dumps(outcome), flush=True)
    return outcome


def copy_documents(source, target, report):
    copier_path = HERE / "deploy" / "qa" / "copiar-documentos.py"
    spec = importlib.util.spec_from_file_location("copiar_documentos", copier_path)
    copier = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(copier)
    with report.open("w") as stream:
        counts = copier.migrar(source, target, stream)
    print(json.dumps(counts), flush=True)
    if counts.get("conflicto"):
        raise RuntimeError("Hay colisiones conservadas y pendientes de conciliación")


def verify_container(service):
    runtime.wait_health(service)
    runtime.run("docker", "exec", service["container"], "sh", "-ec", """
        grep -F ' /home/desarrollo/Documentos/rrhh ' /proc/self/mountinfo | grep -Fq ' - cifs '
        test -w /var/lib/feriados/cola
        file=$(mktemp /home/desarrollo/Documentos/rrhh/.prueba.XXXXXX)
        trap 'rm -f "$file"' EXIT
        printf prueba > "$file"
        test "$(cat "$file")" = prueba
    """)


def snapshot(manifest, service):
    # El helper incorpora el respaldo SQL, la configuración y la imagen.
    runtime.prepare(manifest)
    subprocess.run(["tar", "-C", str(ROOT), "-czf", str(HERE / "volumen-original.tar.gz"), "."], check=True)
    subprocess.run(["gzip", "-t", str(HERE / "volumen-original.tar.gz")], check=True)
    (HERE / "volumen-original.sha256").write_text(
        runtime.digest(HERE / "volumen-original.tar.gz") + "  volumen-original.tar.gz\n")
    verify_mount()
    original = runtime.inspect(service["container"])
    copy_documents(ROOT, QNAP, HERE / "inventario-inicial.jsonl")
    verify_references(original, ROOT, HERE / "referencias-origen.json")
    verify_references(original, QNAP, HERE / "referencias-qnap.json")
    runtime.save_json(HERE / "almacenamiento-preparado.json", {"fecha": runtime.stamp()})


def config_for(original, service):
    new = copy.deepcopy(original["Config"])
    new["Image"] = service["image"]
    new["Hostname"] = ""
    new["HostConfig"] = copy.deepcopy(original["HostConfig"])
    mounts = new["HostConfig"]
    binds = mounts.get("Binds") or []
    mounts["Binds"] = [item for item in binds if Path(item.split(":")[1]) != ROOT]
    mounts["Binds"].extend([
        "/srv/feriados-storage:/home/desarrollo/Documentos:rslave",
        f"{QUEUE}:/var/lib/feriados/cola:rw",
    ])
    settings = runtime.environment(original)
    settings.update(DOC_CONTINGENCIA_HABILITADA="true", DOC_CONTINGENCIA_RAIZ=str(ROOT),
                    DOC_CONTINGENCIA_COLA="/var/lib/feriados/cola",
                    DOC_CONTINGENCIA_MAX_BYTES="1073741824", DOC_CONTINGENCIA_RESERVA_BYTES="1073741824",
                    DOC_CONTINGENCIA_INTERVALO_MS="30000")
    new["Env"] = [f"{key}={value}" for key, value in settings.items()]
    labels = json.loads(runtime.run("docker", "image", "inspect", service["image"]))[0]["Config"]["Labels"]
    new["Labels"] = {**(new["Labels"] or {}), **labels}
    new["NetworkingConfig"] = {"EndpointsConfig": {
        network: {"Aliases": [alias for alias in details.get("Aliases") or [] if alias != original["Id"][:12]]}
        for network, details in original["NetworkSettings"]["Networks"].items()
    }}
    return new


def deploy(manifest, service):
    if not (HERE / "almacenamiento-preparado.json").exists():
        raise RuntimeError("Falta el respaldo de almacenamiento")
    name = service["container"]
    previous = name + "-backup-" + manifest["release"]
    original = json.loads((BACKUP / (name + ".json")).read_text())
    if runtime.inspect(name)["Id"] != original["Id"] or runtime.exists(previous):
        raise RuntimeError("El contenedor de origen difiere del respaldado")
    verify_mount()
    ddl = HERE / "docs" / "sql" / "cola-documentos.sql"
    mysql(original, ddl.read_text())
    config = config_for(original, service)
    runtime.run("docker", "rename", name, previous)
    try:
        runtime.run("docker", "stop", previous)
        copy_documents(ROOT, QNAP, HERE / "inventario-corte.jsonl")
        baseline = verify_references(original, ROOT, HERE / "referencias-origen-corte.json")
        migrated = verify_references(original, QNAP, HERE / "referencias-qnap-corte.json")
        if any(set(migrated[table]["faltantes"]) - set(baseline[table]["faltantes"]) for table in baseline):
            raise RuntimeError("Hay nuevas referencias faltantes después de copiar")
        runtime.engine("POST", "/containers/create?name=" + name, config)
        runtime.run("docker", "start", name)
        verify_container(service)
        runtime.save_json(HERE / "activado.json", {
            "fecha": runtime.stamp(), "contenedor_anterior": previous,
            "commit": service["commit"], "imagen": service["image"],
        })
    except BaseException:
        if runtime.exists(name):
            recent = runtime.inspect(name)
            try:
                runtime.run("docker", "stop", name)
                if mysql(recent, "SELECT COUNT(*) FROM cola_documentos;") != "0":
                    raise RuntimeError("Hay cargas confirmadas que deben reconciliarse")
                copy_documents(QNAP, ROOT, HERE / "inventario-auto-reversion.jsonl")
            except BaseException:
                runtime.run("docker", "start", name)
                raise
        runtime.rollback_one(manifest, service)
        raise


def rollback(manifest, service):
    name = service["container"]
    previous = name + "-backup-" + manifest["release"]
    if not runtime.exists(previous):
        raise RuntimeError("Falta el contenedor anterior")
    active = runtime.inspect(name)
    if active["Config"]["Image"] != service["image"]:
        raise RuntimeError("Esta entrega no es la versión activa")
    verify_mount()
    runtime.run("docker", "stop", name)
    try:
        if mysql(active, "SELECT COUNT(*) FROM cola_documentos;") != "0":
            raise RuntimeError("La reversión requiere conciliar la cola primero")
        copy_documents(QNAP, ROOT, HERE / "inventario-reversion.jsonl")
        verify_references(active, ROOT, HERE / "referencias-reversion.json")
    except BaseException:
        runtime.run("docker", "start", name)
        raise
    runtime.rollback_one(manifest, service)
    runtime.wait_health(service)


if __name__ == "__main__":
    os.umask(0o077)
    assert socket.gethostname().split(".")[0] == "Srv-Intranet"
    manifest = json.loads(runtime.MANIFEST.read_text())
    service, = manifest["services"]
    assert service["container"] == "new-solicitudes-container"
    assert re.fullmatch(r"intranet-\d{4}\.\d{2}\.\d{2}\.\d+", manifest["release"])
    with (runtime.BASE / ".deploy.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        {"prepare": snapshot, "deploy": deploy, "rollback": rollback}[sys.argv[1]](manifest, service)
