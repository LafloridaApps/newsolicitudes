#!/usr/bin/env python3
"""Prepara publicaciones del stack de Solicitudes y Feriados."""
import argparse
import datetime
import importlib.util
import json
import os
from pathlib import Path
import re
import shlex
import socket
import subprocess
import sys
import tarfile
import tempfile
from zoneinfo import ZoneInfo

HERE = Path(__file__).resolve().parent
REPO = HERE.parent
# Destinos internos fijos. La dirección se compara con la resolución DNS del alias
# antes de abrir SSH, para impedir que un alias manipulado desvíe la publicación.
TARGETS = {
    'server-app': ('192.168.122.65', '/opt/qa-replica/newsolicitudes-releases'),  # NOSONAR
    'intranet': ('192.168.10.49', '/home/desarrollo/intranet/newsolicitudes-releases'),  # NOSONAR
    'desarrollo': ('192.168.10.45', '/home/desarrollo/.newsolicitudes-desarrollo'),  # NOSONAR
    'produccion': ('192.168.10.43', '/home/desarrollo/.newsolicitudes-produccion'),  # NOSONAR
}
PROJECTS = ('smcapis', 'api-departamentos', 'api-funcionarios', 'newsolicitudes', 'app-feriados')
VERSION = re.compile(r'[a-z0-9][a-z0-9._-]{0,63}')
FERIADOS_SESSION_PATH = '/auth-funcionario/me'


def load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def git(root, *args, **kwargs):
    return subprocess.check_output(['git', '-C', str(root), *args], text=True, **kwargs).strip()


def integration(root, main, source, version):
    if subprocess.run(['git', '-C', str(root), 'merge-base', '--is-ancestor', main, source]).returncode == 0:
        return source
    if subprocess.run(['git', '-C', str(root), 'merge-base', '--is-ancestor', source, main]).returncode == 0:
        return main
    try:
        tree = git(root, 'merge-tree', '--write-tree', main, source, stderr=subprocess.PIPE)
    except subprocess.CalledProcessError:
        raise ValueError(f'{root.name}: resuelve la integración de tu rama con main antes de publicar') from None
    return git(root, 'commit-tree', tree, '-p', main, '-p', source, '-m', f'Entrega {version}')


def stage_source(root, project, revision, temp, packer):
    source = temp / project
    source.mkdir()
    paths = (['feriados-app/src', 'feriados-app/public', 'feriados-app/deploy/intranet',
              'feriados-app/package.json', 'feriados-app/package-lock.json',
              'feriados-app/index.html', 'feriados-app/vite.config.js'] if project == 'app-feriados'
             else ['src', '.mvn', 'pom.xml', 'mvnw'])
    # ls-tree permite omitir directorios opcionales sin leer el árbol de trabajo.
    paths = git(root, 'ls-tree', '-z', '--name-only', revision, '--', *paths).rstrip('\0').split('\0')
    if not paths[0]:
        raise ValueError(f'{project}: el commit no contiene el contexto de compilación')
    archive = temp / 'git.tar'
    subprocess.run(['git', '-C', str(root), 'archive', '-o', str(archive), revision, '--', *paths], check=True)
    with tarfile.open(archive) as tar:
        tar.extractall(source, filter='data')
    if project == 'app-feriados':
        source /= 'feriados-app'
    files = packer.source_files(source, project == 'app-feriados')
    return packer.archive(source, files, temp / f'{project}.tar.gz')


def promote(receipt, gitflow):
    records = receipt['projects']
    for project, record in records.items():
        root, revision = record['root'], record['revision']
        if git(root, 'rev-parse', 'main') not in (record['main'], revision):
            raise ValueError(f'{project}: main cambió desde la preparación')
        checkout = gitflow.main_checkout(root)
        if checkout and not gitflow.clean(checkout):
            raise ValueError(f'{project}: el checkout de main contiene cambios pendientes')
        tags = git(root, 'tag', '--list', receipt['version'])
        if tags and git(root, 'rev-parse', f'refs/tags/{receipt["version"]}^{{commit}}') != revision:
            raise ValueError(f'{project}: el tag ya corresponde a otro commit')
    for record in records.values():
        root, revision = record['root'], record['revision']
        if not git(root, 'tag', '--list', receipt['version']):
            git(root, 'tag', '-a', receipt['version'], revision, '-m', f'Entrega {receipt["version"]}')
        if git(root, 'rev-parse', 'main') != revision:
            gitflow.move_main(root, record['main'], revision)


def project_root(project):
    return REPO if project == 'newsolicitudes' else REPO.parent / project


def build_parser():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('target', choices=TARGETS)
    parser.add_argument('action', choices=('publicar', 'revertir'))
    parser.add_argument('version', nargs='?')
    parser.add_argument('--proyecto', action='append', choices=PROJECTS,
                        help='Publica solo este componente. Puede repetirse.')
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--dry-run', action='store_true')
    mode.add_argument('--check', action='store_true')
    mode.add_argument('--recover', metavar='VERSION')
    mode.add_argument('--diagnostico', metavar='VERSION',
                      help='Resume errores de arranque guardados en server-app.')
    mode.add_argument('--migrar-reprogramacion', action='store_true',
                      help='Aplica el DDL de reprogramación a la base de Solicitudes en server-app.')
    mode.add_argument('--continuar', action='store_true',
                      help='Completa o verifica la última activación en server-app sin reconstruir.')
    return parser


def validate_selection(parser, args):
    if not args.proyecto:
        return
    if args.action != 'publicar' or args.check or args.recover or args.diagnostico \
            or args.migrar_reprogramacion or args.continuar:
        parser.error('--proyecto se usa al publicar o con --dry-run')


def validate_recover(parser, args, stable):
    if args.recover and (not stable or args.action != 'publicar' or args.version):
        parser.error('--recover aplica a una publicación versionada de intranet o producción')


def validate_server_modes(parser, args):
    if args.diagnostico and (args.target != 'server-app' or args.action != 'publicar' or args.version):
        parser.error('--diagnostico se usa con subir-server-app.sh y una versión')
    if args.migrar_reprogramacion and (args.target != 'server-app' or args.action != 'publicar' or args.version):
        parser.error('--migrar-reprogramacion se usa con subir-server-app.sh')
    if args.continuar and (args.target != 'server-app' or args.action != 'publicar' or args.version):
        parser.error('--continuar se usa con subir-server-app.sh')


def validate_revert(parser, args):
    if args.action == 'revertir' and (args.version or args.dry_run):
        parser.error('La reversión selecciona la última entrega activa del servidor')


def validate_version(parser, args, stable):
    version = args.diagnostico or args.recover or args.version or (
        f'{args.target}-{datetime.datetime.now(ZoneInfo("America/Santiago")):%Y%m%d-%H%M%S-%f}')
    invalid = not VERSION.fullmatch(version) or version == 'latest'
    if invalid or (stable and not version.startswith(args.target + '-')):
        parser.error(f'Versión inválida para {args.target}')
    return version


def validate_args(parser, args):
    stable = args.target in ('intranet', 'produccion')
    validate_selection(parser, args)
    validate_recover(parser, args, stable)
    validate_server_modes(parser, args)
    validate_revert(parser, args)
    return validate_version(parser, args, stable)


def dry_run(proyectos_elegidos):
    for project in PROJECTS:
        if project not in proyectos_elegidos:
            print(f'{project}: OMITIR (fuera de la selección)')
            continue
        root = project_root(project)
        print(f'{project}: {git(root, "branch", "--show-current")} {git(root, "rev-parse", "--short", "HEAD")}')


def target_settings(target):
    ip, base = TARGETS[target]
    if {entry[4][0] for entry in socket.getaddrinfo(target, 22, socket.AF_INET)} != {ip}:
        raise ValueError(f'{target} debe resolver a {ip}')
    user = os.environ.get('DEPLOY_USER', 'desarrollo')
    if not re.fullmatch(r'[a-z_][a-z0-9_-]*', user):
        raise ValueError('Usuario SSH inválido')
    compose = '/opt/qa-replica/compose.json' if target == 'server-app' else os.environ.get('DEPLOY_COMPOSE', '')
    if compose and not Path(compose).is_absolute():
        raise ValueError('DEPLOY_COMPOSE debe ser una ruta absoluta en el servidor')
    sudo = target == 'server-app' or os.environ.get('DEPLOY_SUDO') == '1'
    return base, f'{user}@{target}', compose, sudo


class Remote:
    """Sesión SSH con un staging temporal y el runtime de publicación."""

    def __init__(self, target, base, destination, compose, sudo, temp):
        self.target = target
        self.base = base
        self.destination = destination
        self.compose = compose
        self.sudo = sudo
        self.staging = None
        self.ssh = ['-F', '/dev/null', '-o', 'StrictHostKeyChecking=yes', '-o', 'ControlMaster=auto',
                    '-o', 'ControlPersist=60', '-o', f'ControlPath={temp}/ssh']

    def run(self, command, capture=False):
        return subprocess.run(['ssh', *self.ssh, *([] if capture else ['-t']), self.destination, command],
                              text=True, check=True, stdout=subprocess.PIPE if capture else None).stdout

    def runtime(self, action, extra=''):
        command = ['python3', '-B', f'{self.staging}/runtime.py', action, self.target,
                   self.base, self.compose, extra]
        if self.sudo:
            command = ['sudo', *command]
        invocation = shlex.join(command)
        if action in ('state', 'active'):
            # Conservar el terminal para sudo, con la salida estructurada en un canal aparte.
            output = shlex.quote(f'{self.staging}/output')
            self.run(f'umask 077; {invocation} > {output}')
            return self.run(f'cat -- {output}', capture=True)
        return self.run(invocation)

    def upload(self, *paths):
        subprocess.run(['scp', *self.ssh, *map(str, paths), f'{self.destination}:{self.staging}/'], check=True)

    def open(self):
        # /tmp remoto es intencional: mktemp -d crea el directorio de forma atómica con
        # umask 077 y luego se valida el patrón exacto antes de usarlo en upload/cleanup.
        staging = self.run('umask 077; mktemp -d /tmp/newsolicitudes.XXXXXXXXXX',  # NOSONAR
                           capture=True).strip()
        if not re.fullmatch(r'/tmp/newsolicitudes\.[a-zA-Z0-9]{10}', staging):  # NOSONAR
            raise ValueError('Ruta temporal remota inesperada')
        self.staging = staging

    def close(self):
        if self.staging:
            subprocess.run(['ssh', *self.ssh, '-o', 'BatchMode=yes', self.destination,
                            'rm -rf -- ' + shlex.quote(self.staging)],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        subprocess.run(['ssh', *self.ssh, '-O', 'exit', self.destination],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def run_action(args, remote, version):
    if args.continuar:
        remote.runtime('resume')
        return True
    if args.migrar_reprogramacion:
        remote.upload(REPO / 'docs' / 'sql' / 'subrogancia-reprogramacion-ceropapel.sql')
        remote.runtime('migrate-reprogramacion')
        return True
    if args.diagnostico:
        remote.runtime('diagnose', version)
        return True
    if args.check:
        remote.runtime('check')
        return True
    if args.action == 'revertir':
        remote.runtime('rollback')
        return True
    return False


def integrate(root, project, version, revision, gitflow, active):
    if git(root, 'tag', '--list', version):
        raise ValueError(f'{project}: el tag {version} ya existe')
    main_revision = git(root, 'rev-parse', 'refs/heads/main')
    checkout = gitflow.main_checkout(root)
    if checkout and not gitflow.clean(checkout):
        raise ValueError(f'{project}: el checkout de main contiene cambios pendientes')
    revision = integration(root, main_revision, revision, version)
    deployed = gitflow.active_revision(root, active)
    if subprocess.run(['git', '-C', str(root), 'merge-base', '--is-ancestor',
                       deployed, revision]).returncode != 0:
        raise ValueError(f'{project}: la propuesta debe incorporar el commit activo {deployed[:12]}')
    return main_revision, revision, deployed


def compute_changed(target, project, active, record, revision, deployed, stable):
    fingerprint = active[project]['source_sha256']
    if stable or not fingerprint:
        changed = revision != deployed
    else:
        changed = fingerprint != record['source_sha256']
    if target in ('server-app', 'intranet') and project == 'app-feriados':
        changed |= active[project]['session_path'] != FERIADOS_SESSION_PATH
    changed &= target != 'server-app' or record['branch'] != 'main'
    return changed


def prepare_record(target, project, active, version, stable, temp, packer, gitflow):
    root = project_root(project)
    branch = git(root, 'branch', '--show-current')
    if not branch:
        raise ValueError(f'{project}: selecciona una rama antes de publicar')
    revision = git(root, 'rev-parse', 'HEAD')
    record = {'root': str(root), 'branch': branch, 'source_revision': revision}
    deployed = active[project]['revision']
    if stable:
        record['main'], revision, deployed = integrate(root, project, version, revision,
                                                       gitflow, active[project])
    record['revision'] = revision
    record['source_sha256'] = stage_source(root, project, revision, temp, packer)
    record['changed'] = compute_changed(target, project, active, record, revision, deployed, stable)
    print(f'{project} {branch} {revision[:12]}: ' + ('PUBLICAR' if record['changed'] else 'OMITIR'), flush=True)
    return record


def collect_records(args, active, version, stable, proyectos_elegidos, temp, packer, gitflow):
    records = {}
    for project in active:
        if project not in proyectos_elegidos:
            print(f'{project}: OMITIR (fuera de la selección)', flush=True)
            continue
        records[project] = prepare_record(args.target, project, active, version, stable,
                                          temp, packer, gitflow)
    return records


def build_manifest(target, active, records, version):
    # El manifiesto del frontend es público. Excluir rutas locales y metadatos operativos.
    metadata = {project: {key: estado[key] for key in ('revision', 'source_sha256')} | {'changed': False}
                for project, estado in active.items() if project not in records}
    metadata.update({project: {key: record[key] for key in ('revision', 'source_sha256', 'changed')}
                     for project, record in records.items()})
    manifest = {'version': version, 'projects': metadata}
    if target == 'server-app':
        manifest['frontend_build_args'] = {'VITE_FUNCIONARIO_SESSION_PATH': FERIADOS_SESSION_PATH}
    elif target in ('intranet', 'produccion'):
        manifest['frontend_build_args'] = {'VITE_MAIN_MENU_URL': 'https://intranet.laflorida.cl/home'}
        if target == 'intranet':
            manifest['frontend_build_args']['VITE_FUNCIONARIO_SESSION_PATH'] = FERIADOS_SESSION_PATH
    return manifest


def save_receipt(receipt_path, receipt):
    receipt_path.parent.mkdir(mode=0o700, exist_ok=True)
    with receipt_path.open('x') as output:
        json.dump(receipt, output, indent=2)


def activate(target, remote, version, stable, receipt, gitflow):
    try:
        remote.runtime('publish', version)
        if stable:
            promote(receipt, gitflow)
            print(f'main local actualizado y tag {version} creado en cada repositorio participante')
    except (OSError, ValueError, subprocess.CalledProcessError):
        if stable:
            print(f'Para conciliar Git tras una interrupción: subir-{target}.sh --recover {version}',
                  file=sys.stderr)
        raise


def recover(remote, receipt_path, version, gitflow):
    receipt = json.loads(receipt_path.read_text())
    if remote.runtime('active').strip() != version:
        raise ValueError('El servidor no confirma esa entrega como activa')
    promote(receipt, gitflow)
    print(f'main local y tags verificados para {version}')


def publish(args, remote, version, stable, proyectos_elegidos, temp, frontend, tools):
    gitflow = load('git_release', frontend / 'deploy' / 'intranet' / 'git_release.py') if stable else None
    common = Path(git(REPO, 'rev-parse', '--path-format=absolute', '--git-common-dir'))
    receipt_path = common / 'publicaciones-solicitudes' / f'{version}.json'
    if args.recover:
        recover(remote, receipt_path, version, gitflow)
        return
    if stable and receipt_path.exists():
        raise ValueError(f'Ya existe un recibo para {version}. Usa --recover o elige otra versión.')
    active = json.loads(remote.runtime('state'))
    packer = load('stack_packer', tools / 'publicar.py')
    records = collect_records(args, active, version, stable, proyectos_elegidos, temp, packer, gitflow)
    selected = [project for project, record in records.items() if record['changed']]
    if not selected:
        print('Las ramas seleccionadas no requieren reemplazar contenedores.')
        return
    receipt = {'version': version, 'projects': records}
    if stable:
        save_receipt(receipt_path, receipt)
    manifest = build_manifest(args.target, active, records, version)
    payload = temp / 'request.json'
    payload.write_text(json.dumps({'manifest': manifest, 'active': active}))
    remote.upload(payload, *(temp / f'{project}.tar.gz' for project in selected))
    activate(args.target, remote, version, stable, receipt, gitflow)


def main():
    parser = build_parser()
    args = parser.parse_args()
    version = validate_args(parser, args)
    proyectos_elegidos = set(args.proyecto or PROJECTS)
    if args.dry_run:
        dry_run(proyectos_elegidos)
        return

    base, destination, compose, sudo = target_settings(args.target)
    stable = args.target in ('intranet', 'produccion')
    frontend = REPO.parent / 'app-feriados' / 'feriados-app'
    tools = frontend / 'deploy' / 'desarrollo-local'
    with tempfile.TemporaryDirectory(prefix='solicitudes-') as directory:
        temp = Path(directory)
        remote = Remote(args.target, base, destination, compose, sudo, temp)
        try:
            remote.open()
            remote.upload(HERE / 'runtime.py', tools / 'release.py', HERE / 'intranet' / 'release_runtime.py')
            if not run_action(args, remote, version):
                publish(args, remote, version, stable, proyectos_elegidos, temp, frontend, tools)
        finally:
            remote.close()


if __name__ == '__main__':
    os.umask(0o077)
    try:
        main()
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        raise SystemExit(f'Operación interrumpida: {error}')
