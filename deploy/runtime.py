#!/usr/bin/env python3
"""Construye y activa imágenes en el servidor, conservando el estado anterior."""
import copy
import fcntl
import json
import os
from pathlib import Path
import re
import shutil
import signal
import socket
import subprocess
import sys
import urllib.parse

import release as stack
from release_runtime import engine, exists

HERE = Path(__file__).resolve().parent
NAMES = {
    'smcapis': 'smcapis-container',
    'api-departamentos': 'api-departamentos-container',
    'api-funcionarios': 'api-funcionarios-container',
    'newsolicitudes': 'new-solicitudes-container',
    'app-feriados': 'app-feriados',
}
# Verificación directa de intranet: la IP fija evita depender del alias o del DNS.
INTRANET_ORIGIN = 'http://192.168.10.49'  # NOSONAR
JOURNAL_FILE = 'journal.json'
REQUEST_FILE = 'request.json'
PENDING_FILE = 'pending.json'
CURRENT_FILE = 'current.json'
COMPOSE_AFTER_FILE = 'compose.after.json'
COMPOSE_BEFORE_FILE = 'compose.before.json'
BEFORE_SUFFIX = '.before.json'


def assert_candidates_running(candidate):
    for name in candidate.names:
        state = stack.inspect(name)['State']
        if not state['Running']:
            raise RuntimeError(f'{name} se detuvo durante el arranque '
                               f'(código {state["ExitCode"]}, OOM={state["OOMKilled"]})')


def check_candidate(candidate, check, seconds=150):
    def probe():
        assert_candidates_running(candidate)
        check()

    stack.wait_check(probe, seconds=seconds)


def diagnose(base, version):
    if not re.fullmatch(r'[a-z0-9][a-z0-9._-]{0,63}', version):
        raise ValueError('Versión inválida')
    attempts = sorted((base / version).glob('candidate-failure-*'))
    if not attempts:
        raise ValueError(f'No hay diagnósticos de candidatos para {version}')
    attempt = attempts[-1]
    for name, state in json_file(attempt / 'states.json').items():
        if state['Running']:
            continue
        log_path = attempt / f'{name}.log'
        log = log_path.read_text(errors='replace')
        print(f'{name}: código {state["ExitCode"]}, OOM={state["OOMKilled"]}')
        # Mostrar clases y nombres de esquema, sin copiar mensajes que puedan contener credenciales.
        causes = re.findall(r'Caused by: ((?:[A-Za-z_$][\w$]*\.)+[A-Za-z_$][\w$]*):', log)
        for cause in dict.fromkeys(causes):
            print(f'  {cause}')
        for problem in schema_problems(log):
            print(f'  {problem}')
        print(f'  Registro privado: {log_path}')


def schema_problems(log):
    identifier = r"\[[\w.`\"]+\]"
    sql_type = r"\[[\w#(), .-]+\]"
    prefix = r"Schema[- ]validation: "
    patterns = (
        rf"{prefix}(missing (?:table|sequence) {identifier})",
        rf"{prefix}(missing column {identifier} in table {identifier})",
        rf"{prefix}(wrong column type encountered in column {identifier} in table {identifier}; "
        rf"found {sql_type}, but expecting {sql_type})",
        rf"{prefix}(sequence {identifier} defined inconsistent increment-size; "
        r"found \[-?\d+\] but expecting \[-?\d+\])",
        r"(Missing (?:index|unique constraint) named `[\w.]+` on table `[\w.]+`)",
    )
    return dict.fromkeys(problem for pattern in patterns for problem in re.findall(pattern, log))


def parse_assignments(entries):
    pairs = (entry.partition('=') for entry in entries)
    return {key: value for key, separator, value in pairs if separator}


def solicitudes_database(container):
    settings = parse_assignments(container['Config']['Env'])
    overrides = parse_assignments(arg for arg in (container['Config'].get('Cmd') or [])
                                  if arg.startswith('--spring.datasource.'))
    url = overrides.get('--spring.datasource.url', settings.get('SPRING_DATASOURCE_URL'))
    if url:
        if not url.startswith('jdbc:mysql://'):
            raise ValueError('La URL JDBC de Solicitudes no identifica una base MySQL')
        endpoint = urllib.parse.urlsplit(url[5:])
        host, port, database = endpoint.hostname, endpoint.port or 3306, endpoint.path.lstrip('/')
    else:
        host, port, database = settings.get('HOST'), 3306, settings.get('DB')
    if not host or not re.fullmatch(r'\w+', database or '', re.ASCII):
        raise ValueError('No se pudo identificar el servidor y esquema MySQL de Solicitudes')
    user = overrides.get('--spring.datasource.username', settings.get('SPRING_DATASOURCE_USERNAME', settings.get('DB_USER')))
    password = overrides.get('--spring.datasource.password', settings.get('SPRING_DATASOURCE_PASSWORD', settings.get('DB_PASSWORD')))
    if not user or password is None:
        raise ValueError('No se pudieron identificar las credenciales MySQL del contenedor')
    return host, port, database, user, password


def migrate_reprogramacion(compose):
    _, running = inventory(compose, 'server-app')
    backend = running['newsolicitudes']
    host, port, database, user, password = solicitudes_database(backend)
    mysql_image = stack.inspect('qa-mysql')['Image']
    backend_client = ['docker', 'run', '--rm', '--network', f'container:{backend["Id"]}',
                      '-e', 'MYSQL_PWD', '--entrypoint', 'mysql', mysql_image,
                      '--protocol=TCP', f'--host={host}', f'--port={port}', f'--user={user}',
                      '--connect-timeout=5', '--batch', '--skip-column-names', database]
    backend_env = {**os.environ, 'MYSQL_PWD': password}
    password_file = Path('/opt/qa-replica/qa-mysql-root')
    env = {**os.environ, 'MYSQL_PWD': password_file.read_text().rstrip('\r\n')}
    query = ['docker', 'exec', '-i', '-e', 'MYSQL_PWD', 'qa-mysql', 'mysql',
             '-uroot', '--batch', '--skip-column-names', database]
    identify = ['-e', 'SELECT @@server_uuid, DATABASE()']
    backend_identity = subprocess.check_output(backend_client + identify, env=backend_env, text=True).strip()
    qa_identity = subprocess.check_output(query + identify, env=env, text=True).strip()
    if not backend_identity or backend_identity != qa_identity:
        raise ValueError('Solicitudes apunta a otra instancia MySQL. No se modificó ninguna base.')
    print(f'Solicitudes usa qa-mysql/{database}. Aplicando las columnas de reprogramación.', flush=True)
    with (HERE / 'subrogancia-reprogramacion-ceropapel.sql').open('rb') as migration:
        subprocess.run(query, stdin=migration, env=env, check=True)
    subprocess.run(backend_client + ['-e',
                                     'SELECT cero_papel_reprogramacion_id, cero_papel_reprogramacion_rut, '
                                     'cero_papel_reprogramacion_inicio, cero_papel_reprogramacion_fin '
                                     'FROM subrogancia LIMIT 0'],
                   env=backend_env, check=True)
    print('Verificadas las cuatro columnas desde la conexión de Solicitudes.')


def json_file(path):
    return json.loads(path.read_text())


def compose_inventory(compose, target):
    config = json_file(compose)
    if target == 'server-app':
        mapping = stack.service_mapping(config)
    else:
        mapping = {project: service for service, spec in config['services'].items()
                   for project, name in NAMES.items() if spec.get('container_name', service) == name}
    running = {project: stack.inspect(single_container(compose, service))
               for project, service in mapping.items()}
    return mapping, running


def standalone_inventory():
    if exists('feriados-app-container') and not exists(NAMES['app-feriados']):
        raise ValueError('El frontend usa un contenedor legado. Verifica sus puertos y configuración antes de publicar.')
    mapping = {project: name for project, name in NAMES.items() if exists(name)}
    running = {project: stack.inspect(name) for project, name in mapping.items()}
    for container in running.values():
        labels = container['Config'].get('Labels') or {}
        if 'com.docker.compose.project' in labels:
            raise ValueError('Indica DEPLOY_COMPOSE con el Compose JSON existente del servidor')
    return mapping, running


def validate_inventory(target, running):
    if 'newsolicitudes' not in running or (target in ('server-app', 'intranet') and set(running) != set(NAMES)):
        raise ValueError('Faltan contenedores esperados en el inventario del servidor')


def validate_mounts(running):
    for project, container in running.items():
        if not container['State']['Running']:
            raise ValueError(f'{project}: el contenedor existente no está activo')
        for mount in container['Mounts']:
            destination = mount['Destination'].rstrip('/')
            if project != 'app-feriados' and (destination in ('', '/app') or destination.endswith('.jar')):
                raise ValueError(f'{project}: un volumen montado oculta el código de la imagen')


def inventory(compose, target):
    if compose:
        mapping, running = compose_inventory(compose, target)
    else:
        mapping, running = standalone_inventory()
    validate_inventory(target, running)
    validate_mounts(running)
    return mapping, running


def single_container(compose, service):
    ids = stack.compose('ps', '-q', service, path=compose, capture=True).splitlines()
    if len(ids) != 1:
        raise ValueError(f'{service}: se esperaba un contenedor activo de Compose')
    return ids[0]


def summarize(running, target):
    result = {}
    for project, container in running.items():
        image = stack.inspect(container['Image'], image=True)
        labels = image['Config'].get('Labels') or {}
        result[project] = {
            'container_id': container['Id'],
            'image_id': container['Image'],
            'revision': labels.get('org.opencontainers.image.revision'),
            'source_sha256': labels.get('local.source.sha256'),
            'version': labels.get('org.opencontainers.image.version') or container['Config']['Image'].rsplit(':', 1)[-1],
        }
        if target in ('server-app', 'intranet') and project == 'app-feriados':
            try:
                url = stack.live_base(container, project) + '/version.json'
                manifest = json.loads(stack.get(url)[1])
                result[project]['session_path'] = manifest.get('frontend_build_args', {}).get(
                    'VITE_FUNCIONARIO_SESSION_PATH')
            except (OSError, ValueError):
                result[project]['session_path'] = None
    return result


def verify_project(project, container, version, selected):
    origin = stack.live_base(container, project)
    if project == 'app-feriados':
        expected = version if project in selected else None
        if version:
            stack.wait_check(lambda: stack.check_frontend(origin, expected), seconds=45)
        else:
            stack.wait_check(lambda: stack.get(origin + '/home'), seconds=45)
    elif version:
        stack.wait_check(lambda: stack.check_backend(project, origin))
    else:
        def health():
            if json.loads(stack.get(origin + '/actuator/health')[1]).get('status') != 'UP':
                raise ValueError(f'{project}: salud distinta de UP')
        stack.wait_check(health)


def verify_intranet(version, selected):
    from urllib.request import Request, urlopen

    def proxy_get(url):
        with urlopen(Request(url, headers={'Host': 'intranet.laflorida.cl'}), timeout=8) as response:
            return response.headers.get_content_type(), response.read()

    original = stack.get
    stack.get = proxy_get
    try:
        expected = version if 'app-feriados' in selected else None
        stack.wait_check(lambda: stack.check_frontend(INTRANET_ORIGIN, expected, '/feriados'), seconds=45)
        for name in ('usuarios', 'modulos'):
            path = f'/solicitudes/{name}/pagina?page=0&size=1&busqueda='
            stack.check_page(json.loads(proxy_get(INTRANET_ORIGIN + path)[1]))
    finally:
        stack.get = original


def verify(target, running, version=None, selected=()):
    for project, container in running.items():
        verify_project(project, container, version, selected)
    if target == 'server-app' and version:
        expected = version if 'app-feriados' in selected else None
        stack.wait_check(lambda: stack.check_frontend('http://127.0.0.1', expected, '/feriados'), seconds=45)
    if target == 'intranet' and version:
        verify_intranet(version, selected)


def replace_standalone(original, image, project, backup):
    name = original['Name'].lstrip('/')
    config = copy.deepcopy(original['Config'])
    image_config = stack.inspect(image, image=True)['Config']
    for key in ('Entrypoint', 'Cmd', 'WorkingDir', 'User', 'Healthcheck'):
        config.pop(key, None)
        if key in image_config:
            config[key] = image_config[key]
    config.update(Image=image, Hostname='', HostConfig=copy.deepcopy(original['HostConfig']))
    if project != 'app-feriados':
        config['Cmd'] = stack.SAFE_ARGS + [f'--server.port={stack.PORTS[project]}']
    config['Labels'] = {**(config.get('Labels') or {}), **(image_config.get('Labels') or {})}
    endpoints = {}
    for network, data in original['NetworkSettings']['Networks'].items():
        endpoints[network] = {key: data[key] for key in ('Aliases', 'IPAMConfig') if data.get(key)}
    config['NetworkingConfig'] = {'EndpointsConfig': endpoints}
    stack.docker('stop', name)
    stack.docker('rename', name, backup)
    engine('POST', '/containers/create?name=' + urllib.parse.quote(name), config)
    stack.docker('start', name)


def apply_compose(compose, config, services):
    preview = compose.with_name('.newsolicitudes-preview-' + str(os.getpid()) + '.json')
    try:
        stack.write_json(preview, config)
        stack.compose('config', '--quiet', path=preview)
    finally:
        preview.unlink(missing_ok=True)
    stack.write_json(compose, config)
    stack.compose('up', '-d', '--no-deps', '--no-build', '--pull', 'never', *services, path=compose)


def restore_state(compose, delivery):
    journal = json_file(delivery / JOURNAL_FILE)
    if journal['compose'] != str(compose or ''):
        raise ValueError('Usa el mismo DEPLOY_COMPOSE de la publicación')
    return journal, journal['selected']


def restore_compose(compose, delivery, journal, selected):
    current = json_file(compose)
    planned = json_file(delivery / COMPOSE_AFTER_FILE)
    previous = json_file(delivery / COMPOSE_BEFORE_FILE)
    for service in selected.values():
        allowed = (planned['services'][service], previous['services'][service],
                   journal['original_services'][service])
        if current['services'][service] not in allowed:
            raise ValueError(f'{service}: Compose cambió por fuera de esta entrega')
        current['services'][service] = previous['services'][service]
    apply_compose(compose, current, list(selected.values()))


def restore_container(delivery, journal, project, version):
    snapshot = json_file(delivery / f'{project}{BEFORE_SUFFIX}')
    name = snapshot['Name'].lstrip('/')
    backup = f'{name}-before-{version}'
    if exists(backup):
        if stack.inspect(backup)['Id'] != snapshot['Id']:
            raise ValueError(f'{project}: el respaldo no coincide')
        if exists(name):
            if stack.inspect(name)['Image'] != journal['images'][project]:
                raise ValueError(f'{project}: el contenedor activo pertenece a otra entrega')
            stack.docker('rm', '-f', name)
        stack.docker('rename', backup, name)
    if stack.inspect(name)['Id'] != snapshot['Id']:
        raise ValueError(f'{project}: no se encuentra el contenedor anterior')
    if not stack.inspect(name)['State']['Running']:
        stack.docker('start', name)


def restore_standalone(delivery, journal, selected):
    version = delivery.name
    for project in reversed(selected):
        restore_container(delivery, journal, project, version)


def verify_restored(target, compose, delivery, selected):
    _, running = inventory(compose, target)
    for project in selected:
        snapshot = json_file(delivery / f'{project}{BEFORE_SUFFIX}')
        if running[project]['Image'] != snapshot['Image']:
            raise ValueError(f'{project}: la imagen anterior no se recuperó')
    verify(target, running)


def restore(target, compose, delivery):
    journal, selected = restore_state(compose, delivery)
    if compose:
        restore_compose(compose, delivery, journal, selected)
    else:
        restore_standalone(delivery, journal, selected)
    verify_restored(target, compose, delivery, selected)
    stack.write_json(delivery / 'rolled-back.json', {'restored': list(selected)})


def build(delivery, request, selected):
    manifest = request['manifest']
    all_projects = stack.PROJECTS
    try:
        # El constructor existente recorre PROJECTS para empaquetar, probar y etiquetar.
        stack.PROJECTS = tuple(selected)
        stack.build(delivery, manifest)
    finally:
        stack.PROJECTS = all_projects
    return manifest


def resume_state(base, compose, pending, current):
    pointer = pending if pending.exists() else current
    if not pointer.exists():
        raise ValueError('No hay una activación registrada. Inicia una publicación nueva.')
    version = json_file(pointer)['version']
    delivery = base / version
    journal = json_file(delivery / JOURNAL_FILE)
    request = json_file(delivery / REQUEST_FILE)
    if journal['compose'] != str(compose) or (delivery / 'rolled-back.json').exists():
        raise ValueError('El estado registrado no permite continuar la activación')
    return pointer, version, delivery, journal, request


def expected_images(journal, request):
    return {project: journal['images'].get(project, state['image_id'])
            for project, state in request['active'].items()}


def find_missing_projects(compose, mapping, request, selected, expected, pending, pointer):
    missing = []
    for project, image in expected.items():
        ids = stack.compose('ps', '-q', mapping[project], path=compose, capture=True).splitlines()
        if len(ids) > 1:
            raise ValueError(f'{project}: Compose reporta más de un contenedor activo')
        actual = stack.inspect(ids[0])['Image'] if ids else None
        if actual != image:
            if pointer != pending or project not in selected or actual not in (
                    None, request['active'][project]['image_id']):
                raise ValueError(f'{project}: la imagen activa no corresponde a esta entrega')
            missing.append(project)
    return missing


def resume_compose(compose, delivery, journal, request, selected, expected, pending, pointer):
    config = json_file(compose)
    planned = json_file(delivery / COMPOSE_AFTER_FILE)
    mapping = stack.service_mapping(config)
    missing = find_missing_projects(compose, mapping, request, selected, expected, pending, pointer)
    for project, service in selected.items():
        target_spec = planned['services'][service]
        spec = config['services'][service]
        if spec != target_spec:
            if pointer != pending or spec != journal['original_services'][service]:
                raise ValueError(f'{service}: Compose cambió fuera de la entrega')
            config['services'][service] = target_spec
            if project not in missing:
                missing.append(project)
    if missing:
        apply_compose(compose, config, [selected[project] for project in missing])


def resume_qa(base, compose, pending, current):
    pointer, version, delivery, journal, request = resume_state(base, compose, pending, current)
    selected = journal['selected']
    expected = expected_images(journal, request)
    resume_compose(compose, delivery, journal, request, selected, expected, pending, pointer)
    running = inventory(compose, 'server-app')[1]
    if any(running[project]['Image'] != image for project, image in expected.items()):
        raise ValueError('Las imágenes activas no coinciden tras reanudar')
    verify('server-app', running, version, selected)
    if pointer == pending:
        stack.write_json(current, {'version': version})
        pending.unlink()
    print(f'Entrega {version} activa y verificada.', flush=True)


def current_inventory(compose, target, active, message):
    mapping, running = inventory(compose, target)
    if summarize(running, target) != active:
        raise ValueError(message)
    return mapping, running


def select_changes(mapping, projects):
    return {project: mapping[project] for project, metadata in projects.items() if metadata['changed']}


def stage_delivery(delivery, selected, request):
    for project in selected:
        shutil.copyfile(HERE / f'{project}.tar.gz', delivery / f'{project}.tar.gz')
    stack.write_json(delivery / REQUEST_FILE, request)


def build_candidate(version, running, images, delivery, selected):
    original_image_name = stack.image_name
    frontend_version = version if 'app-feriados' in selected else None
    stack.image_name = lambda project, _: images.get(project, running[project]['Image'])
    candidate = stack.Candidates(running, version)
    try:
        candidate._reserve_ports()
        candidate._assign_addresses()
        for project in stack.PROJECTS:
            candidate._start_candidate(project)
        for project in stack.PROJECTS[:-1]:
            check_candidate(candidate, lambda p=project: stack.check_backend(p, candidate.local[p]))
        check_candidate(candidate, lambda: stack.check_frontend(
            candidate.local['app-feriados'], frontend_version), seconds=45)
    except BaseException:
        candidate.save_diagnostics(delivery)
        print(f'Consultar el diagnóstico: ./deploy/subir-server-app.sh --diagnostico {version}', flush=True)
        raise
    finally:
        stack.image_name = original_image_name
        candidate.cleanup()
    return candidate


def update_service(spec, project, target, addresses):
    if project == 'app-feriados':
        stack._update_frontend(spec)
    elif target == 'server-app':
        stack._update_backend(spec, project, addresses)
    else:
        spec['command'] = stack.SAFE_ARGS + [f'--server.port={stack.PORTS[project]}']
        spec.pop('healthcheck', None)


def write_compose_plan(compose, delivery, version, target, mapping, running,
                       selected, manifest, candidate, journal):
    original = json_file(compose)
    planned, previous = copy.deepcopy(original), copy.deepcopy(original)
    journal['original_services'] = {service: original['services'][service] for service in selected.values()}
    # Tráfico interno entre contenedores de la red de Compose; no hay TLS dentro de esa red.
    addresses = {project: f'http://{service}:{stack.PORTS[project]}' for project, service in mapping.items()}  # NOSONAR
    if target == 'server-app' and candidate.host:
        addresses = {project: f'http://127.0.0.1:{stack.PORTS[project]}' for project in mapping}
    for project, service in selected.items():
        tag = f'image-{project}:rollback-{version}'
        stack.docker('tag', running[project]['Image'], tag)
        previous['services'][service]['image'] = tag
        previous['services'][service].pop('build', None)
        spec = planned['services'][service]
        spec['image'] = manifest['projects'][project]['image']
        stack._strip_build_keys(spec)
        update_service(spec, project, target, addresses)
    stack.write_json(delivery / COMPOSE_BEFORE_FILE, previous)
    stack.write_json(delivery / COMPOSE_AFTER_FILE, planned)
    return planned


def prepare_journal(base, compose, delivery, version, target, mapping, running,
                    selected, images, manifest, candidate):
    journal = {'compose': str(compose or ''), 'selected': selected, 'images': images}
    for project in selected:
        stack.write_json(delivery / f'{project}{BEFORE_SUFFIX}', running[project])
        if not compose and exists(f'{running[project]["Name"].lstrip("/")}-before-{version}'):
            raise ValueError(f'{project}: ya existe un contenedor de respaldo')
    planned = None
    if compose:
        planned = write_compose_plan(compose, delivery, version, target, mapping, running,
                                     selected, manifest, candidate, journal)
    current = base / CURRENT_FILE
    preceding = json_file(current)['version'] if current.exists() else None
    journal['preceding'] = preceding
    stack.write_json(delivery / JOURNAL_FILE, journal)
    return planned


def check_live_images(running, live, images):
    for project, before in running.items():
        expected = images.get(project, before['Image'])
        if live[project]['Image'] != expected:
            raise ValueError(f'{project}: la imagen activa no coincide')


def activate_delivery(target, compose, planned, delivery, running, selected, images,
                      manifest, version, base, pending):
    try:
        if compose:
            apply_compose(compose, planned, list(selected.values()))
        else:
            for project in selected:
                original = running[project]
                replace_standalone(original, manifest['projects'][project]['image'], project,
                                   f'{original["Name"].lstrip("/")}-before-{version}')
        _, live = inventory(compose, target)
        check_live_images(running, live, images)
        verify(target, live, version, selected)
        stack.write_json(base / CURRENT_FILE, {'version': version})
    except BaseException:
        print(f'Falló {version}. Restaurando la versión anterior.', flush=True)
        restore(target, compose, delivery)
        pending.unlink()
        raise
    pending.unlink()


def publish(target, base, compose, version):
    request = json_file(HERE / REQUEST_FILE)
    mapping, running = current_inventory(
        compose, target, request['active'],
        'El inventario cambió durante la preparación. Vuelve a generar el plan.')
    delivery = base / version
    delivery.mkdir(mode=0o700)
    selected = select_changes(mapping, request['manifest']['projects'])
    stage_delivery(delivery, selected, request)
    manifest = build(delivery, request, selected)
    images = {project: manifest['projects'][project]['image_id'] for project in selected}
    candidate = None
    if target == 'server-app':
        candidate = build_candidate(version, running, images, delivery, selected)
    current_inventory(compose, target, request['active'],
                      'Los contenedores cambiaron durante la construcción')
    planned = prepare_journal(base, compose, delivery, version, target, mapping, running,
                              selected, images, manifest, candidate)
    pending = base / PENDING_FILE
    stack.write_json(pending, {'version': version})
    activate_delivery(target, compose, planned, delivery, running, selected, images,
                      manifest, version, base, pending)
    print(f'Entrega {version} activa y verificada.', flush=True)


def parse_args():
    action, target, root, compose_path, version = sys.argv[1:]
    base = Path(root)
    compose = Path(compose_path) if compose_path else None
    os.umask(0o077)
    return action, target, base, compose, version


def validate_host(target):
    known_hosts = {'server-app': 'server-app', 'intranet': 'srv-intranet'}
    if target in known_hosts and socket.gethostname().split('.')[0].lower() != known_hosts[target]:
        raise ValueError(f'El hostname remoto no coincide con el esperado para {target}')


def validate_action_target(action, target):
    if action == 'migrate-reprogramacion' and target != 'server-app':
        raise ValueError('La migración se ejecuta exclusivamente en server-app')
    if action == 'resume' and target != 'server-app':
        raise ValueError('Este modo de continuación es exclusivo de server-app')


def report_inventory(action, compose, target):
    mapping, running = inventory(compose, target)
    if action == 'state':
        print(json.dumps(summarize(running, target)))
    else:
        for project, service in mapping.items():
            print(f'{project}: {service}')


def report_active(base, compose, target):
    if (base / PENDING_FILE).exists():
        raise ValueError('Existe una operación pendiente de recuperación')
    version = json_file(base / CURRENT_FILE)['version']
    _, running = inventory(compose, target)
    journal = json_file(base / version / JOURNAL_FILE)
    request = json_file(base / version / REQUEST_FILE)
    for project, container in running.items():
        expected = journal['images'].get(project, request['active'][project]['image_id'])
        if container['Image'] != expected:
            raise ValueError(f'{project}: las imágenes activas cambiaron desde la publicación')
    print(version)


def require_no_pending(pending, message):
    if pending.exists():
        raise ValueError(message)


def rollback(target, base, compose, pending, current):
    pointer = pending if pending.exists() else current
    if not pointer.exists():
        raise ValueError('No hay una entrega registrada con respaldo de reversión')
    delivery = base / json_file(pointer)['version']
    # Si una reversión se interrumpe, el mismo comando completa la recuperación.
    stack.write_json(pending, {'version': delivery.name})
    restore(target, compose, delivery)
    preceding = json_file(delivery / JOURNAL_FILE)['preceding']
    if preceding:
        stack.write_json(current, {'version': preceding})
    else:
        current.unlink(missing_ok=True)
    pending.unlink()
    print(f'Versión anterior a {delivery.name} restaurada y comprobada.')


def lock_path_for(target, base):
    return {
        'server-app': base.parent / 'feriados-releases' / '.release.lock',
        'intranet': base.parent / '.deploy.lock',
    }.get(target, base / '.lock')


def dispatch_locked(action, target, base, compose, version):
    pending, current = base / PENDING_FILE, base / CURRENT_FILE
    if action == 'resume':
        resume_qa(base, compose, pending, current)
    elif action == 'migrate-reprogramacion':
        require_no_pending(pending, 'Hay una publicación pendiente de recuperación')
        migrate_reprogramacion(compose)
    elif action == 'publish':
        require_no_pending(pending, 'Hay una publicación pendiente. Recupera la versión anterior antes de publicar.')
        publish(target, base, compose, version)
    elif action == 'rollback':
        rollback(target, base, compose, pending, current)


def run_locked(action, target, base, compose, version):
    base.mkdir(mode=0o700, parents=True, exist_ok=True)
    lock_path = lock_path_for(target, base)
    lock_path.parent.mkdir(mode=0o700, exist_ok=True)
    with lock_path.open('a') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        dispatch_locked(action, target, base, compose, version)


def main():
    action, target, base, compose, version = parse_args()
    validate_host(target)
    if action == 'diagnose':
        diagnose(base, version)
        return
    validate_action_target(action, target)
    if action in ('check', 'state'):
        report_inventory(action, compose, target)
        return
    if action == 'active':
        report_active(base, compose, target)
        return
    run_locked(action, target, base, compose, version)


if __name__ == '__main__':
    def terminate(signum, frame):
        raise KeyboardInterrupt

    signal.signal(signal.SIGTERM, terminate)
    signal.signal(signal.SIGHUP, terminate)
    try:
        main()
    except (OSError, ValueError, RuntimeError, subprocess.CalledProcessError) as error:
        print(f'Operación remota interrumpida: {error}', file=sys.stderr)
        sys.exit(1)
