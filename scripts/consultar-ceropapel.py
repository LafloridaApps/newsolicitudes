#!/usr/bin/env python3
"""Consultas de soporte para la API de subrogancias de Cero Papel v1.12."""

import argparse
import datetime
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid


class SinRedireccion(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class ErrorConsulta(Exception):
    pass


def log(evento, **datos):
    print(json.dumps({"hora": datetime.datetime.now(datetime.timezone.utc).isoformat(),
                      "evento": evento, **datos}, ensure_ascii=False), file=sys.stderr)


def codigo_seguro(valor):
    if isinstance(valor, str) and re.fullmatch(r"[A-Z][A-Z_]{2,63}", valor):
        return valor
    return None


def leer_json(respuesta):
    datos = json.loads(respuesta.read())
    if not isinstance(datos, dict):
        raise ValueError("Se esperaba un objeto")
    return datos


def llamar(base, endpoint, parametros, operacion):
    llamada = str(uuid.uuid4())
    contexto = {"operacionId": operacion, "llamadaId": llamada, "endpoint": endpoint}
    solicitud = urllib.request.Request(base + endpoint,
                                       data=json.dumps(parametros).encode(),
                                       headers={"Content-Type": "application/json",
                                                "Accept": "application/json"})
    log("inicio", **contexto)
    inicio = time.monotonic()
    http = None
    codigo = None
    try:
        with urllib.request.build_opener(SinRedireccion()).open(solicitud, timeout=30) as respuesta:
            http = respuesta.status
            datos = leer_json(respuesta)
    except urllib.error.HTTPError as error:
        with error:
            http = error.code
            try:
                codigo = codigo_seguro(leer_json(error).get("codigo"))
            except (ValueError, OSError):
                pass
        resultado = "ERROR_HTTP"
    except (ValueError, OSError) as error:
        resultado = "RESPUESTA_INVALIDA" if isinstance(error, ValueError) else "SIN_CONFIRMACION"
    else:
        codigo = codigo_seguro(datos.get("codigo"))
        resultado = {"OK": "OK", "ERROR": "RECHAZO"}.get(str(datos.get("estado")), "RESPUESTA_INVALIDA")
    log("fin", **contexto, http=http, codigo=codigo, resultado=resultado,
        duracionMs=round((time.monotonic() - inicio) * 1000))
    if resultado != "OK":
        raise ErrorConsulta(f"{endpoint}: {resultado}, referencia {llamada}")
    return datos


def positivo(valor):
    try:
        numero = int(valor)
    except ValueError as error:
        raise argparse.ArgumentTypeError("Indique un entero positivo") from error
    if numero <= 0:
        raise argparse.ArgumentTypeError("Indique un entero positivo")
    return numero


def fecha(valor):
    if re.fullmatch(r"\d{4}-\d{2}-\d{2}( \d{2}:\d{2}:\d{2})?", valor):
        try:
            datetime.datetime.fromisoformat(valor)
            return valor
        except ValueError:
            pass
    raise argparse.ArgumentTypeError("Use AAAA-MM-DD o AAAA-MM-DD HH:MM:SS")


def argumentos(argv):
    parser = argparse.ArgumentParser(description=__doc__)
    comando = parser.add_subparsers(dest="consulta", required=True)
    tarea = comando.add_parser("tarea", help="Consultar una programación o un término por tare_id")
    tarea.add_argument("tare_id", type=positivo)
    listado = comando.add_parser("listar", help="Listar subrogancias de Cero Papel")
    listado.add_argument("--subr-id", type=positivo)
    listado.add_argument("--perf-id", type=positivo)
    listado.add_argument("--rut", type=positivo, help="Sin dígito verificador")
    listado.add_argument("--estado", action="append", choices=("vigente", "programada", "terminada"))
    listado.add_argument("--fecha-desde", type=fecha)
    listado.add_argument("--fecha-hasta", type=fecha)
    valores = vars(parser.parse_args(argv))
    consulta = valores.pop("consulta")
    if consulta == "listar" and not any(valores[k] for k in ("subr_id", "perf_id", "rut")):
        parser.error("Indique al menos --subr-id, --perf-id o --rut")
    return consulta, {k: v for k, v in valores.items() if v is not None}


def main(argv=None):
    consulta, parametros = argumentos(argv)
    base = os.environ.get("CEROPAPEL_BASE_URL", "").rstrip("/") + "/"
    usuario = os.environ.get("CEROPAPEL_USUARIO")
    clave = os.environ.get("CEROPAPEL_PASSWORD")
    url = urllib.parse.urlsplit(base)
    if (url.scheme not in ("http", "https") or not url.hostname
            or url.username or url.password or url.query or url.fragment or not usuario or not clave):
        sys.exit("Configure CEROPAPEL_BASE_URL, CEROPAPEL_USUARIO y CEROPAPEL_PASSWORD en el entorno.")
    operacion = str(uuid.uuid4())
    try:
        acceso = llamar(base, "autenticacion.php", {"usuario": usuario, "pass": clave}, operacion)
        token = acceso.get("token")
        if not isinstance(token, str) or not token.strip():
            raise ErrorConsulta(f"Cero Papel no devolvió un token válido, operación {operacion}")
        endpoint = "consultarProgramacionSubrogancia.php" if consulta == "tarea" else "listarSubrogancias.php"
        datos = llamar(base, endpoint, {**parametros, "token": token}, operacion)
        campos = (("estado", "tare_id", "modo", "estado_programacion", "perf_id", "rut_subrogante",
                   "subrogante", "fecha_inicio", "fecha_fin", "subr_id", "fecha_inicio_real",
                   "fecha_termino_real", "motivo") if consulta == "tarea" else ("estado", "total", "subrogancias"))
        print(json.dumps({k: datos[k] for k in campos if k in datos}, ensure_ascii=False, indent=2))
    except ErrorConsulta as error:
        sys.exit(str(error))


if __name__ == "__main__":
    main()
