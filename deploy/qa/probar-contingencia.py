#!/usr/bin/env python3
"""Prueba de integración en server-app con esquema, volumen y puerto aislados."""
import hashlib
import json
import os
import re
import secrets
import shutil
import subprocess
import sys
import tempfile
import time
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import urlopen


def run(*args, **kwargs):
    return subprocess.run(args, check=True, **kwargs)


def output(*args, **kwargs):
    return subprocess.check_output(args, text=True, **kwargs).strip()


def mysql(sql):
    return output("docker", "exec", "-i", "-e", "MYSQL_PWD", "qa-mysql",
                  "mysql", "-uroot", "-NB", input=sql)


def wait_until(check, message, timeout=100):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        try:
            if check():
                return
        except (OSError, HTTPError):
            pass
        time.sleep(1)
    raise RuntimeError(message)


def main(image, ddl):
    assert output("hostname", "-s") == "server-app"
    smb = Path("/mnt/permisos-fac")
    assert output("findmnt", "-rn", "-T", str(smb), "-o", "SOURCE,FSTYPE") == "//192.168.10.77/Permisos_FAC cifs"
    original = json.loads(output("docker", "inspect", "new-solicitudes-container"))[0]
    network = next(iter(original["NetworkSettings"]["Networks"]))
    token = secrets.token_hex(5)
    database = f"feriados_cola_{token}"
    login = f"fac_{token}"
    password = secrets.token_hex(30)
    candidate = f"feriados-cola-{token}"
    base = Path(tempfile.mkdtemp(prefix="feriados-cola-", dir="/opt/qa-replica"))
    remote = Path(tempfile.mkdtemp(prefix="prueba-", dir=smb / "app-feriados" / "server-app"))
    protected = base / "montaje"
    destination = protected / "qnap"
    remote_root = "/home/desarrollo/rrhh/documentos"
    queue = base / "cola"
    schema_created = False
    port = "18081"
    url = f"http://127.0.0.1:{port}"

    def activate():
        run("mount", "--bind", str(remote), str(destination))

    def api(path):
        with urlopen(url + path, timeout=4) as response:
            return response.read()

    def healthy():
        return json.loads(api("/actuator/health"))["status"] == "UP"

    def upload(label, payload, expected):
        upload_file = base / f"{label}.docx"
        upload_file.write_bytes(payload)
        code = output("curl", "-sS", "--max-time", "10", "-o", str(base / "respuesta.json"),
                      "-w", "%{http_code}", "-F", f"nombrePlantilla={label}",
                      "-F", f"file=@{upload_file}", url + "/solicitudes/doc/upload")
        assert code == str(expected), (label, code, (base / "respuesta.json").read_text())
        result = mysql(f"SELECT doc_file FROM {database}.doc_templates WHERE nombre = '{label}';")
        if expected != 200:
            assert not result
            assert "cola de documentos" in (base / "respuesta.json").read_text()
        return result

    def files_in_queue():
        return sum(path.is_file() for path in queue.iterdir())

    def download(name, payload):
        assert hashlib.sha256(api("/solicitudes/doc/download/" + name)).digest() == hashlib.sha256(payload).digest()

    try:
        destination.mkdir(parents=True)
        queue.mkdir()
        run("mount", "--bind", str(protected), str(protected))
        run("mount", "--make-rprivate", str(protected))
        run("mount", "-o", "remount,bind,ro", str(protected))
        run("mount", "--make-rshared", str(protected))
        activate()

        mysql(f"""
            CREATE DATABASE {database};
            CREATE USER '{login}'@'%' IDENTIFIED BY '{password}';
            GRANT ALL PRIVILEGES ON {database}.* TO '{login}'@'%';
            CREATE TABLE {database}.doc_templates LIKE solicitudes.doc_templates;
            USE {database};
            {ddl.read_text()}
        """)
        schema_created = True
        settings = dict(entry.split("=", 1) for entry in original["Config"]["Env"] if "=" in entry)
        settings.update(DB=database, DB_USER=login, DB_PASSWORD=password,
                        DOC_CONTINGENCIA_HABILITADA="true", DOC_CONTINGENCIA_RAIZ=remote_root,
                        DOC_CONTINGENCIA_COLA="/var/lib/feriados/cola",
                        DOC_CONTINGENCIA_MAX_BYTES="1024", DOC_CONTINGENCIA_RESERVA_BYTES="1048576",
                        DOC_CONTINGENCIA_INTERVALO_MS="2000",
                        SPRING_JPA_HIBERNATE_DDL_AUTO="update")
        env_file = base / "candidato.env"
        env_file.write_text("".join(f"{key}={value}\n" for key, value in settings.items()))
        run("docker", "run", "-d", "--name", candidate, "--network", network,
            "--env-file", str(env_file), "--add-host", "host.docker.internal:host-gateway",
            "-p", f"127.0.0.1:{port}:8081",
            "--mount", f"type=bind,src={protected},dst=/home/desarrollo/rrhh,bind-propagation=rslave",
            "--mount", f"type=bind,src={queue},dst=/var/lib/feriados/cola",
            "-e", "DOC_CONTINGENCIA_RAIZ=/home/desarrollo/rrhh/qnap",
            "-e", "RUTA_TEMPLATES=/home/desarrollo/rrhh/qnap/templates",
            "-e", "RUTA_DOCUMENTOS=/home/desarrollo/rrhh/qnap/decretos",
            image, stdout=subprocess.DEVNULL)
        wait_until(healthy, "El candidato no arrancó")
        print("Candidato saludable con QNAP", flush=True)

        normal = b"feriados-qa-carga-normal"
        name = upload("normal", normal, 200)
        final = remote / "templates" / name
        wait_until(lambda: final.is_file() and files_in_queue() == 0, "Carga normal no sincronizada")
        assert hashlib.sha256(final.read_bytes()).digest() == hashlib.sha256(normal).digest()
        download(name, normal)
        print("Carga normal, descarga y SHA-256 en QNAP correctos", flush=True)

        run("umount", str(destination))
        run("docker", "exec", candidate, "sh", "-ec",
            'if test -f "$RUTA_TEMPLATES/$1"; then exit 1; fi; if touch /home/desarrollo/rrhh/qnap/prohibido 2>/dev/null; then exit 1; fi',
            "_", name)
        offline = b"feriados-qa-carga-durante-caida"
        pending = upload("caida", offline, 200)
        conflict = upload("conflicto", b"contenido-de-la-cola", 200)
        upload("relleno", b"x" * 2048, 503)
        assert files_in_queue() == 2
        run("docker", "restart", candidate, stdout=subprocess.DEVNULL)
        wait_until(healthy, "El candidato no arrancó sin QNAP")
        download(pending, offline)
        print("Arranque sin QNAP, descarga tras reinicio y límite de cola correctos", flush=True)

        (remote / "templates" / conflict).write_bytes(b"contenido-previo-QNAP")
        activate()
        synced = remote / "templates" / pending
        wait_until(lambda: synced.is_file() and files_in_queue() == 1, "La cola no se sincronizó al reconectar")
        wait_until(lambda: mysql(f"SELECT COUNT(*) FROM {database}.cola_documentos WHERE conflicto=1;") == "1",
                   "La colisión no quedó registrada")
        assert hashlib.sha256(synced.read_bytes()).digest() == hashlib.sha256(offline).digest()
        assert (remote / "templates" / conflict).read_bytes() == b"contenido-previo-QNAP"
        download(pending, offline)
        download(conflict, b"contenido-de-la-cola")
        assert "reserva de disco alcanzada" in output("docker", "logs", candidate, stderr=subprocess.STDOUT)
        print("Reconexión automática, SHA-256 y conservación de ambas versiones en la colisión correctos", flush=True)
    finally:
        if subprocess.run(["docker", "inspect", candidate], stdout=subprocess.DEVNULL,
                          stderr=subprocess.DEVNULL).returncode == 0:
            subprocess.run(["docker", "logs", "--tail", "80", candidate], check=False,
                           stdout=sys.stderr, stderr=sys.stderr)
            run("docker", "rm", "-f", candidate, stdout=subprocess.DEVNULL)
        for point in (destination, protected):
            if subprocess.run(["mountpoint", "-q", str(point)]).returncode == 0:
                run("umount", str(point))
        shutil.rmtree(remote)
        shutil.rmtree(base)
        if schema_created:
            assert re.fullmatch(r"feriados_cola_[0-9a-f]{10}", database)
            mysql(f"DROP DATABASE {database}; DROP USER '{login}'@'%';")


if __name__ == "__main__":
    os.umask(0o077)
    main(sys.argv[1], Path(sys.argv[2]))
