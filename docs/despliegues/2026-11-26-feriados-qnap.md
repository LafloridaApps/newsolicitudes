# Contingencia QNAP de App Feriados

La API de App Feriados corre en `new-solicitudes-container` y usa la base MySQL `solicitudes`. En `server-app` quedó instalada la imagen `image-newsolicitudes:qa-20261126-contingencia-r1`. Se construyó sobre el paquete fuente exacto del backend que estaba desplegado, con los cambios de almacenamiento aplicados y las mismas imágenes base fijadas por digest. El frontend conserva su publicación. Producción en `192.168.10.49` queda pendiente de autorización.

| Componente | Ubicación en QA |
| --- | --- |
| Archivos en QNAP | `//192.168.10.77/Permisos_FAC/app-feriados/server-app/documentos/` |
| Montaje SMB en el host | `/mnt/permisos-fac` |
| Montaje protegido del servicio en el host | `/opt/qa-replica/feriados-storage/documentos` |
| Ruta lógica dentro del contenedor | `/home/desarrollo/rrhh/documentos` |
| Cola persistente en el host | `/opt/qa-replica/feriados-cola` |
| Cola dentro del contenedor | `/var/lib/feriados/cola` |
| Respaldo con hashes | `/opt/qa-replica/feriados-contingencia-respaldo.OdBMdB/` |
| Imagen, inventarios y registros de pruebas | `/opt/qa-replica/feriados-contingencia-qa-20261126-r1/` |

Se copiaron 1.636 archivos del QNAP anterior y se verificó su SHA-256. Los 484 archivos del volumen local original eran duplicados idénticos. El último pase con el backend detenido volvió a comprobar los 1.636 archivos. Las 291 referencias existentes de `decreto.documento_path` y las 2 de `doc_templates.doc_file` se conservaron. Se encontraron sus archivos en la nueva ubicación, sin referencias faltantes, ambiguas o con conflicto.

## Decisión de almacenamiento

Los nuevos documentos se escriben en un volumen local separado y se confirman con el registro de `cola_documentos` en MySQL. La escritura fuerza los datos al disco antes de registrar la entrada. En las operaciones transaccionales de plantillas y decretos, el registro de cola y la referencia de negocio se confirman juntos. Un archivo huérfano por interrupción antes del commit queda en el volumen para revisión y se incluye en el límite. Los descartes de transacciones revertidas se intentan liberar automáticamente.

La cola se consulta antes del QNAP. Una plantilla nueva usa un nombre único, mientras las plantillas existentes conservan su nombre. El sincronizador copia a un temporal y verifica SHA-256 antes y después de publicar. Elimina la copia local tras verificar el destino. Si hay una colisión, conserva la versión local para descarga y la versión existente del QNAP. La entrada queda marcada con `conflicto=1` para conciliación operativa. La configuración asume una instancia que escribe por volumen y entorno.

La cola y la reserva predeterminadas son de 1 GiB cada una. Se ajustan mediante `DOC_CONTINGENCIA_MAX_BYTES` y `DOC_CONTINGENCIA_RESERVA_BYTES`. `DOC_CONTINGENCIA_INTERVALO_MS` controla la frecuencia de sincronización. Ante falta de capacidad, una carga recibe HTTP 503 y se registra una advertencia. Cuando el SMB se desmonta, los archivos disponibles solo en el QNAP reciben HTTP 503. Si el CIFS sigue montado durante una caída de red, las lecturas remotas quedan sujetas a los tiempos de espera de CIFS.

El montaje padre se prepara en modo de solo lectura antes de arrancar Docker. El submontaje CIFS se propaga con `rslave` y systemd reintenta conectarlo cada 30 segundos. La cola tiene su propio volumen. El backend puede iniciar aunque el recurso SMB no esté disponible. El despliegue normal conserva el entorno y los volúmenes del servicio activo. Los candidatos de publicación usan montajes de solo lectura y desactivan la contingencia para evitar competir por la cola del servicio activo.

## Validación

El candidato aislado pasó las pruebas de carga y descarga normales, arranque sin el submontaje CIFS, carga durante el corte, descarga después de reiniciar el contenedor, sincronización automática al reconectar, verificación SHA-256 en la API y en el QNAP, colisión con conservación de ambas versiones y rechazo HTTP 503 con el límite de cola reducido para la prueba. El corte solo afectó al candidato. El backend activo quedó saludable después de recrearse. Verificó escritura en el QNAP y las 293 descargas de decretos y plantillas devolvieron el mismo SHA-256 que sus archivos remotos. Se probaron el reinicio del contenedor y la propagación del submontaje. El reinicio completo de la VM y una reversión real quedan sin ejecutar.

## Reversión en QA

Con el QNAP accesible, ejecutar desde `server-app`:

```bash
sudo -v
sudo env MYSQL_PWD="$(cat /opt/qa-replica/qa-mysql-root)" \
  /opt/qa-replica/feriados-contingencia-qa-20261126-r1/operacion/deploy/qa/revertir-contingencia.sh \
  /opt/qa-replica/feriados-contingencia-respaldo.OdBMdB
```

El script comprueba que la cola esté conciliada, replica al destino anterior los archivos nuevos sin sobrescribir contenido, valida todas las referencias y restaura el Compose anterior. Si encuentra entradas pendientes o archivos distintos en la misma ruta, vuelve a arrancar la versión de contingencia para que se puedan conciliar. Conserva el QNAP y la cola. La tabla de cola queda disponible para diagnóstico. En una recuperación completa, los respaldos incluyen `solicitudes.sql.gz`, `imagen.tar.gz`, `volumen-local.tar.gz` y `volumen-qnap.tar.gz` con `SHA256SUMS`. La base de pruebas solo debe restaurarse desde el respaldo si se requiere recuperar esa instantánea.
