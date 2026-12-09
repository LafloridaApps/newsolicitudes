# Subrogancias en CeroPapel: primera integración demo

## Configuración

La URL y clave iniciales provienen de CEROPAPEL_BASE_URL y CEROPAPEL_PASSWORD en el entorno; el usuario inicial es app_test. El panel de Ingreso de subrogancias permite editar la configuración persistida y desactivar globalmente la integración.
Configurar `CEROPAPEL_PASSWORD` en el entorno del proceso Java o del contenedor con la contraseña de prueba proporcionada. La contraseña y el token no se registran en consola ni se incluyen en el código.
`CEROPAPEL_BASE_URL` y `CEROPAPEL_USUARIO` permiten cambiar estos valores.

Si el jefe tiene varios cargos activos, configurar explícitamente el perfil por departamento en las propiedades del servidor, por ejemplo:

```properties
ceropapel.perfiles-por-departamento[10]=20439297
```

El perfil configurado debe aparecer en los perfiles activos del jefe. Sin relación guardada ni configuración explícita, se compara el nombre del departamento local con `uni_nombre` de cada perfil. Se normalizan tildes, mayúsculas, signos, espacios y artículos/preposiciones. Si no viene unidad, se busca la frase completa del departamento en el cargo (al menos dos palabras significativas). Solo se elige una coincidencia única; un perfil único cuyo nombre no coincide también requiere confirmación.

Si no hay coincidencia única, el registro queda `PENDIENTE_PERFIL`. Al crear manualmente se abre un selector de cargos; también aparece “Elegir cargo” en los resultados del mantenedor, para altas manuales y solicitudes aprobadas. La confirmación valida que el cargo siga activo, guarda la relación departamento/perfil/ambiente en `perfil_departamento_cero_papel` y envía después del commit. Se reutiliza esa relación en siguientes envíos, verificando los perfiles activos del jefe. Si dejó de estar disponible, vuelve a pedir confirmación.

Los registros con `ERROR` y sin perfil externo seleccionado pueden resolverse desde esa misma acción, por ejemplo los que fallaron por contraseña ausente o múltiples cargos antes de esta mejora. No se reenvían registros ya enviados ni errores posteriores a seleccionar un perfil, porque su resultado externo podría ser incierto. La confirmación y el envío bloquean el registro para impedir envíos simultáneos.

## Flujo

- Al generar una solicitud que crea una subrogancia, se guarda primero en la base local. Después del commit de la solicitud, se autentica, consulta los perfiles y llama a `activarSubrogancia.php`. No se espera a la aprobación o firma.
- Si falla CeroPapel, se conservan la solicitud y la subrogancia local y se registra el motivo en el log y el estado de integración.
- Las altas del mantenedor se envían automáticamente después del commit local, sin preguntar si se desea enviar. La respuesta incluye `id`, `ceroPapelEstado` y `ceroPapelDetalle`; la pantalla muestra un aviso si el envío falla o no queda confirmado. La selección de un cargo ambiguo sigue requiriendo confirmación. El campo legado `grabarCeroPapel` ya no permite omitir el envío.
- Se envían fechas explícitas de 00:00:00 a 23:59:59, incluyendo el último día. La API v1.12 interpreta las fechas en hora de Chile continental.
- Se acepta inicio desde el día actual en Santiago y término futuro. Si hoy ya pasó la hora de inicio, v1.12 responde con `inmediata_con_termino` y devuelve `subr_id` y el `tare_id` del término. El cliente exige ambos identificadores para confirmar ese modo.
- La consola registra el resultado de los endpoints y los identificadores externos; no registra contraseña ni token.
- Se conservan `ceroPapelEstado`, `ceroPapelPerfilId`, `ceroPapelTareaId` y `ceroPapelSubroganciaId` en la subrogancia. `ENVIADA` indica alta aceptada. El detalle distingue programación futura de activación inmediata con término.
- Ante fallo externo se conserva la aprobación y se registra ERROR. No hay reintentos automáticos: una interrupción podría ocurrir después de que CeroPapel ejecutó la operación.

Las nuevas columnas se crean mediante la configuración existente `spring.jpa.hibernate.ddl-auto=update`.

## Alcance pendiente

Esta etapa implementa altas. Editar, borrar o anular localmente todavía no llama a `caducarSubrogancia.php` ni modifica programaciones externas. El mantenedor muestra el estado de envío, además del estado local del período; no consulta la vigencia remota.
La consulta remota está disponible para soporte mediante el comando descrito abajo. No hay recuperación automática tras caída entre commit y envío, ni reenvío automático de registros procesados.

## Validación

Las pruebas simulan las respuestas HTTP sin acceder al demo y comprueban envío después del commit, ausencia de envío tras rollback, selección del perfil, tratamiento de errores y fechas no futuras. Antes de la prueba real, configurar la contraseña y utilizar funcionarios y perfiles habilitados en demo.

## Validación del subrogante y motivos de rechazo

Antes de activar se consulta `getPerfilesRUT` para el RUT del subrogante. Si no devuelve perfiles activos, se registra `SIN_PERFIL_SUBROGANTE` y no se intenta activar. Un perfil activo no garantiza que pertenezca a la institución del cargo: la respuesta de perfiles no entrega ese identificador y no se compara unidad como si fuera institución. La comprobación definitiva sigue a cargo de `activarSubrogancia`.

El motivo de rechazo o de la validación se guarda en `cero_papel_detalle` y se muestra al guardar y al consultar el mantenedor. La aprobación y el registro local se conservan si falla la operación externa. No se habilitan usuarios ni se crean perfiles en CeroPapel desde esta integración.

## Decisión: alta automática después del commit (2026-11-12)

Contexto: tanto las solicitudes como el mantenedor deben intentar registrar todas las nuevas subrogancias en CeroPapel sin perder el alta local ante fallos externos.

Decisión: el servicio compartido publica siempre el evento de envío tras guardar; el listener lo procesa después del commit. El mantenedor consulta el estado en una transacción nueva para devolver el resultado real. Se completan los endpoints de consulta y confirmación de cargo usados por la pantalla y los estados de integración en búsquedas.

Consecuencias: los fallos externos no revierten el alta. Las solicitudes no muestran alertas de integración; el mantenedor sí. En esa primera etapa se mantuvieron la validación de fecha futura, la selección explícita de cargos ambiguos y la ausencia de reintentos automáticos. No cambia el esquema por esta modificación.

## Trazabilidad de llamadas a la API

Cada envío registra inicio y fin con `subroganciaLocal`, `origen` (AUTOMATICO_SOLICITUD, MANUAL o CONFIRMACION_MANUAL) y estado final. Los envíos omitidos también dejan constancia. Cada llamada HTTP registra inicio y respuesta o error, con `llamadaId`, endpoint, origen e identificador local. Los errores HTTP incluyen el código; los de transporte o respuesta inválida incluyen el tipo de excepción. No se registran cuerpos de peticiones, contraseñas ni tokens. Las consultas manuales de cargos incluyen también el identificador local.

Estos mensajes se emiten mediante el logger del backend; su destino y retención dependen de la configuración de logs del despliegue.

## Control global desde el mantenedor

El panel «Integración Cero Papel» muestra el estado y permite guardar URL, usuario y clave al administrador con módulo CONFIGURACION CERO PAPEL y sesión verificada. La clave no se devuelve al navegador. Desactivar conserva las altas locales con estado DESACTIVADA y bloquea nuevas llamadas externas tanto manuales como automáticas. Reactivar no reenvía registros anteriores ni cambia las programaciones que Cero Papel ya aceptó.

Ver docs/diseno-configuracion-ceropapel.md para instalación, variables, permisos y alcance de una llamada en curso.

## Diagnóstico de soporte con la API v1.12

Desde un entorno de soporte con acceso al servidor y a sus secretos, ejecutar el siguiente comando de solo lectura. El proceso requiere `CEROPAPEL_BASE_URL`, `CEROPAPEL_USUARIO` y `CEROPAPEL_PASSWORD` para la misma institución y el mismo ambiente en que se hizo el alta. La herramienta lee el entorno del proceso y no consulta la configuración persistida por el mantenedor. Si esta última tiene prioridad en la aplicación, el operador debe suministrar a la herramienta la configuración efectiva de forma segura.

```bash
python3 scripts/consultar-ceropapel.py tarea 20512877
python3 scripts/consultar-ceropapel.py listar --subr-id 20512890
python3 scripts/consultar-ceropapel.py listar --perf-id 20439297 --estado vigente \
  --estado programada --estado terminada --fecha-desde 2026-12-01 --fecha-hasta 2026-12-31
```

Los identificadores son de ejemplo. El listado también acepta `--rut` sin dígito verificador y busca al titular y al subrogante. El rango de fechas selecciona períodos que se cruzan con él. Las horas de negocio se interpretan en Chile continental. El comando devuelve el JSON de consulta en la salida estándar, que puede contener datos personales y el motivo de una falla. En la salida de error emite logs en JSON con hora UTC, identificadores de correlación, endpoint, resultado, HTTP, código y duración. La herramienta no está expuesta por la aplicación web.

| Evidencia | Interpretación operativa |
|---|---|
| `VALIDACION_LOCAL` sin llamada a `activarSubrogancia.php` | NewSolicitudes detuvo el alta externa. Revisar fechas y el estado local. |
| Respuesta válida con `estado=ERROR` y `codigo` | Cero Papel respondió y rechazó la petición. El código identifica la causal que informó el proveedor. Un rechazo de permisos, datos o superposición requiere revisar esa causal antes de atribuir el incidente. |
| `resultado=INCIERTO` en la llamada de alta | La aplicación no puede confirmar el efecto remoto. Consultar por tarea si hay `tare_id` o listar por perfil, subrogante y período antes de repetir el alta. Un HTTP 5xx o un fallo de transporte por sí solo no identifica el origen ni confirma si se grabó el alta. |
| `alta confirmada` con `modo=programada` | Cero Papel aceptó la programación. Consultar `tare_id` para comprobar la ejecución. |
| `alta confirmada` con `modo=inmediata_con_termino` | Cero Papel informó activación y devolvió `subr_id`. El `tare_id` permite consultar el término automático. |
| Consulta con `estado_programacion=fallida` | Cero Papel informó que no pudo iniciar la tarea. Revisar `motivo` en el resultado de soporte. |

Para abrir un incidente, conservar la hora del evento, el ambiente, `subroganciaLocal`, `operacionId`, `llamadaId`, endpoint, código HTTP, `codigo` y los identificadores externos disponibles. `operacionId` y `llamadaId` son referencias de los logs de NewSolicitudes. El contrato v1.12 no les da función de idempotencia ni garantiza que el proveedor pueda buscarlas en sus logs.

## Prueba local de reprogramación

La reprogramación está disponible por la ruta interna de soporte cuando se activa el perfil Spring `ceropapel-pruebas` y se configura `CEROPAPEL_LLAVE_SOPORTE` con una clave de prueba. Iniciar el backend local con `SERVER_ADDRESS=127.0.0.1`, agregar `ceropapel-pruebas` a sus perfiles activos y usar una base de datos local y credenciales de demo habilitadas para subrogancias. Hibernate incorpora las cuatro columnas de la reserva mediante el `ddl-auto=update` existente. La ruta interna está deshabilitada sin el perfil y el mantenedor web no envía la clave de soporte.

Crear primero una subrogancia manual para un período futuro y comprobar mediante el comando de soporte que su tarea está `pendiente`. Usar el ID **local** de ese registro en la ruta y enviar siempre los tres datos del reemplazo. Los valores siguientes son de ejemplo. Elegir fechas futuras y un subrogante habilitado en el ambiente.

```bash
curl --silent --show-error --fail-with-body --request PUT \
  --header "X-CeroPapel-Soporte: ${CEROPAPEL_LLAVE_SOPORTE}" \
  --header 'Content-Type: application/json' \
  --data '{"rutSubrogante":222,"fechaInicio":"2026-12-21","fechaFin":"2026-12-22"}' \
  http://127.0.0.1:8081/solicitudes/subrogancia/soporte/123/reprogramar
```

| Resultado | Comprobación |
|---|---|
| HTTP 200 | El resultado incluye `operacionId`, `tareaAnterior` y `tarea`. El período y el identificador local cambian después de confirmar el reemplazo. Consultar ambos identificadores en Cero Papel. |
| HTTP 409 | Una validación impidió el envío o Cero Papel rechazó la operación. En ese caso se conserva la programación original. Si el mensaje menciona una operación pendiente, consultar sus logs antes de actuar. |
| HTTP 502 con referencia a conciliación | La reserva conserva los datos solicitados y se bloquean nuevas reprogramaciones y el borrado local. Revisar `operacionId` en los logs y consultar el `tare_id` anterior y el listado para el perfil. La resolución administrativa de esa reserva todavía requiere reconciliación manual. |

La prueba admite altas manuales confirmadas, con la programación original todavía pendiente. La validación previa compara perfil, tarea, subrogante y período de la programación remota antes de enviar el reemplazo. La reserva se confirma en la base local antes de la llamada mutante y el resultado se guarda en otra transacción. En caso de rechazo confirmado se libera la reserva, conservando las fechas y el identificador originales.

La v1.12 documenta deduplicación por datos y devuelve `existente`. La integración registra ese indicador. Los reintentos automáticos siguen deshabilitados. El término individual por `subr_id` requiere soporte del proveedor.

## Informe de prueba del ingreso manual

El formulario de App Feriados muestra el resultado del último ingreso manual después de guardar. Distingue el guardado en NewSolicitudes, el resultado del alta y el estado que Cero Papel informó en la consulta por `tare_id`. Si el proveedor acepta el alta, el backend verifica la tarea con una llamada de solo lectura fuera del guardado local. Si esa consulta falla, el alta conserva su estado y sus identificadores. El comprobante se puede descargar desde el formulario en texto para adjuntarlo a un informe.

### Evidencia comprobada con proveedor simulado

| Caso | Resultado comprobado |
|---|---|
| Programación futura aceptada | La consulta devuelve la tarea pendiente y una referencia. La verificación solo se autentica y consulta la tarea. |
| Inicio inmediato con término automático | La consulta informa que la subrogancia inició, devuelve el `subr_id` y registra la hora efectiva de inicio en el comprobante. |
| Tarea que no logra iniciar | La consulta devuelve `fallida` y el motivo del proveedor. El alta permanece aceptada. |
| Respuesta de consulta con un identificador distinto | La verificación queda sin confirmar y conserva el `tare_id` del alta y la referencia para soporte. |
| Rechazo de alta o respuesta incierta del envío | El registro local se conserva. El rechazo y la incertidumbre se muestran como resultados distintos. |

### Prueba de aceptación en el demo de La Florida

Usar perfiles y fechas de prueba autorizados. Guardar el comprobante de cada ingreso y anotar ambiente, número local, tarea o subrogancia remota, hora y referencia de consulta. El comprobante corresponde a una observación en el momento del ingreso. Para una observación posterior, soporte consulta la tarea desde el servidor. Ninguna de las observaciones del proveedor real se ejecutó como parte de las pruebas simuladas que documenta esta sección.

1. Crear una subrogancia manual con fecha futura. Esperar **Alta aceptada por Cero Papel** y **Pendiente de ejecución**. Guardar la referencia y consultar el mismo `tare_id` después de la hora programada.
2. Crear otra que empiece el mismo día, con un perfil cuyo período no se superponga. Esperar **Subrogancia iniciada**, modalidad de inicio inmediato con término automático y ambos identificadores. Consultar nuevamente una vez transcurrido el término y comparar la hora efectiva.
3. Revisar un rechazo conocido, como una superposición previamente preparada en demo. Confirmar que el comprobante muestra el registro local y el rechazo, y adjuntar el código informado.
4. Si el alta o la consulta aparece sin confirmar, correlacionar los logs con el número local y la referencia antes de enviar de nuevo o atribuir la falla. En una consulta posterior por tarea, `fallida` y su `motivo` acreditan el resultado que informó Cero Papel.

La confirmación de la tarea en Cero Papel se verifica por separado de la disponibilidad del buzón en App Feriados. Para dar por aprobado el caso de negocio, comprobar ambos durante la vigencia y repetir la consulta después del fin.

## Trazabilidad desde Resultados

```mermaid
erDiagram
    SUBROGANCIA ||--o{ SUBROGANCIA_CEROPAPEL_TRAZA : registra
```

La subrogancia conserva los identificadores y el estado local. Cada fila de trazabilidad representa una etapa de un intento y conserva solamente metadatos de diagnóstico. La consulta `GET /solicitudes/subrogancia/{id}/traza-ceropapel?pagina=0` requiere una sesión verificada y el módulo RRHH o CONFIGURACION CERO PAPEL. Usa un ID local positivo y una página desde cero. Devuelve el estado guardado, los identificadores disponibles y hasta 20 eventos por página, ordenados por el ID del evento más reciente primero. El índice compuesto acota la consulta al registro local. Las credenciales, los cuerpos de llamadas, los RUT y las trazas de excepciones quedan excluidos del historial.

Aplicar [el DDL de la trazabilidad](sql/subrogancia-ceropapel-traza.sql) antes de publicar en ambientes con `ddl-auto=validate`. Los eventos se guardan en una transacción independiente después de que termina la transacción del envío. Los envíos previos a la instalación siguen disponibles en los logs del backend y su último estado guardado se muestra en la búsqueda.

## Eliminar una subrogancia desde el mantenedor

`DELETE /solicitudes/subrogancia/{id}/delete` requiere sesión verificada y el módulo RRHH. Devuelve el resultado del borrado local, el número de tarea si corresponde y si se confirmó la cancelación en Cero Papel. Un registro sin envío remoto ni resultado incierto se puede eliminar localmente.

Para una programación vinculada, NewSolicitudes reserva el registro local y consulta el `tare_id`. Valida que la modalidad sea programada y que coincidan perfil, subrogante y período. Si la tarea sigue pendiente, solicita la cancelación a `caducarSubrogancia.php` con ambos identificadores, `perf_id` y `tare_id`. El borrado local requiere una respuesta `programada_cancelada` que coincida con la tarea o que la consulta confirme que ya fue cancelada. Las tareas activas y las de término automático quedan protegidas de este flujo.

Si Cero Papel rechaza la cancelación se conserva el registro original. Si el resultado queda indeterminado, el registro pasa a `CANCELACION_PENDIENTE`. La acción «Verificar cancelación» consulta la misma tarea y solo completa el borrado si el proveedor confirma que se canceló. El borrado local elimina la trazabilidad asociada a la fila. Los logs del backend conservan las referencias de la operación y su resultado. No se requiere un cambio de esquema para esta operación.
