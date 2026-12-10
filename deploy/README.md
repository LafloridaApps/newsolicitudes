# Despliegue de Solicitudes y Feriados

Ejecuta los scripts desde este checkout. Usan los repositorios vecinos
`app-feriados`, `api-funcionarios`, `api-departamentos` y `smcapis` y reutilizan
el empaquetado, la compilación y las pruebas del stack de `app-feriados`.
Firma y Correo son dependencias externas a este flujo de cinco componentes.

| Entorno | Alias en hosts | Publicación | Reversión |
|---|---|---|---|
| Server-app | `server-app` · 192.168.122.65 | `./deploy/subir-server-app.sh` | `./deploy/revertir-server-app.sh` |
| Intranet | `intranet` · 192.168.10.49 | `./deploy/subir-intranet.sh` | `./deploy/revertir-intranet.sh` |
| Desarrollo | `desarrollo` · 192.168.10.45 | `./deploy/subir-desarrollo.sh` | `./deploy/revertir-desarrollo.sh` |
| Producción | `produccion` · 192.168.10.43 | `./deploy/subir-produccion.sh` | `./deploy/revertir-produccion.sh` |

## Comprobación y selección del entorno

- `--dry-run` muestra ramas y commits locales sin abrir SSH.
- `--check` muestra el inventario remoto sin construir ni reemplazar contenedores.
- `./deploy/subir-server-app.sh --continuar` termina la activación registrada
  si quedó interrumpida. Si la entrega ya está activa, comprueba las imágenes y
  la disponibilidad. Reutiliza las imágenes que ya se construyeron.
- `./deploy/subir-server-app.sh --diagnostico VERSION` resume los errores de
  arranque guardados para una versión. El registro completo queda protegido en
  el servidor.
- Si el diagnóstico indica que faltan las columnas de reprogramación, ejecuta
  `./deploy/subir-server-app.sh --migrar-reprogramacion`. Aplica el DDL
  idempotente después de comprobar que Solicitudes usa la instancia `qa-mysql`.
  Verifica las cuatro columnas con la misma conexión que usa Solicitudes.
  Ejecuta después la publicación con una versión nueva.
- Usa SSH con un host conocido y autenticación para `desarrollo` por defecto.
  `DEPLOY_USER` cambia el usuario. `server-app` usa sudo y
  `/opt/qa-replica/compose.json`. `DEPLOY_SUDO=1` habilita sudo en otros entornos.
- Intranet espera el stack conocido de cinco contenedores. En desarrollo y
  producción, el inventario acepta los contenedores existentes del stack y
  requiere el backend `new-solicitudes-container`. Si los gestiona Compose,
  configura `DEPLOY_COMPOSE` con la ruta absoluta al archivo **JSON original**
  que usa el proyecto en ese servidor. Usa la misma ruta para publicar y revertir.
  Pasa `--check` antes de la primera publicación. El procedimiento conserva los
  puertos publicados, la red y los volúmenes de datos.
- Las imágenes existentes en intranet y producción deben identificar su commit
  mediante `org.opencontainers.image.revision` o un tag Git disponible localmente.
  Si las imágenes instaladas son legadas, identifica primero el commit real.
- El frontend compilado usa el mismo origen para `/solicitudes/` y requiere las
  rutas de proxy existentes. Los despliegues validan el esquema esperado por Java
  y desactivan migraciones e inicializadores automáticos.

## Publicar

Para limitar una entrega a un componente, indica `--proyecto`. Puedes repetirlo
para seleccionar varios. Por ejemplo, `./deploy/subir-intranet.sh --proyecto app-feriados`
mantiene las imágenes activas de los demás componentes. Usa `--dry-run` para
revisar la selección sin conectarte al servidor.

Confirma en cada rama solo los cambios que quieres publicar. Los scripts
empaquetan los commits y construyen las imágenes dentro del servidor de destino.
Los archivos locales pendientes, incluidos los `.env`, quedan fuera del paquete.
`server-app` omite los repositorios en `main` y los contextos que ya están activos.
Si el frontend activo se compiló con otra ruta de sesión, el script vuelve a
construirlo con `/auth-funcionario/me` aunque el commit de trabajo sea el mismo.
Desarrollo publica desde los commits de las ramas seleccionadas.

Intranet y producción integran la rama seleccionada con el `main` local de cada
repositorio que participa. Si la historia se separó, Git genera un commit de
integración. Si hay conflicto o la integración deja fuera el commit activo, se
detiene. Tras verificar las imágenes y la disponibilidad, el script adelanta
`main` local y crea un tag anotado con la versión común. La rama de trabajo
permanece seleccionada. La sincronización de `main` y los tags con el remoto Git
se hace por separado.

Por omisión la versión lleva el entorno y la hora de Chile. Puedes indicar una
explícita, por ejemplo `./deploy/subir-intranet.sh intranet-2026.12.09.1`.
Si SSH se corta después de activar una entrega o falla la promoción local,
`./deploy/subir-intranet.sh --recover intranet-2026.12.09.1` verifica los IDs de
imágenes y concilia `main` y los tags usando el recibo privado local. Producción
acepta la misma opción con su propia versión.

## Restaurar la versión operativa anterior

Ejecuta el script de reversión del entorno. Selecciona automáticamente la
entrega activa o una operación pendiente, recupera las imágenes y la
configuración previa y comprueba la disponibilidad. En servicios independientes
se conservan los contenedores anteriores detenidos. En Compose se guardan las
definiciones y referencias de imagen previas y solo se actualizan los servicios
afectados. Si falla la activación, el script intenta restaurar ese mismo respaldo.

La reversión opera sobre los contenedores. Los tags y `main` registran el
historial de código publicado. Las bases de datos conservan las escrituras
realizadas desde el despliegue. Los flujos anteriores de Intranet y QA tienen sus
propios respaldos y procedimientos de recuperación.

## Estado de verificación

Los alias e IP se comprobaron localmente. Los cuatro servidores solicitaron
autenticación SSH. La topología instalada en desarrollo y producción y la
ejecución real de las publicaciones siguen pendientes de verificación.
