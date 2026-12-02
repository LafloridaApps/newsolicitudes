# Cambio de destino de una derivación vigente

El Visor permite reasignar una solicitud pendiente cuando el departamento receptor debe transferirla a un superior. El permiso `CAMBIAR DESTINO DERIVACION` se asigna desde Administración → Usuarios. Las escrituras de permisos requieren sesión de un usuario con `ADMINISTRACION` y la cabecera `X-Administrar-Usuarios: 1`.

La API de departamentos ya publica `idDeptoSuperior` en el detalle. La API de solicitudes sigue esos vínculos desde el destino vigente y comprueba el destino elegido antes de iniciar la transacción. La cadena permite llegar hasta la Dirección. Administración y Alcaldía quedan fuera de los destinos permitidos.

## Contrato

- `GET /solicitudes/{solicitudId}/cambio-destino` devuelve `derivacionId`, `recepcionId`, los destinos `{id, nombre}` y los cambios `{anterior, nueva, rutOperador, fecha}`. Si la solicitud ya no admite reasignación, devuelve el historial y una lista de destinos vacía.
- `POST /solicitudes/{solicitudId}/cambio-destino` recibe `{derivacionId, destinoId, recepcionId}` y exige la cabecera `X-Cambio-Destino: 1`. El identificador de recepción confirma qué recepción se autoriza quitar. Envíe `null` cuando la derivación esté sin recepción. Devuelve `204`, `409` cuando el movimiento o la recepción cambió, y `422` si el destino queda fuera de la ruta.
- Ambos métodos requieren la sesión de intranet y el permiso específico. Devuelven `401` si la sesión es inválida y `403` si falta el permiso.

## Persistencia

```mermaid
erDiagram
    SOLICITUD ||--o{ DERIVACION : contiene
    DERIVACION ||--o| ENTRADA_DERIVACION : recibe
    DERIVACION ||--o| CAMBIO_DESTINO_DERIVACION : anterior
    DERIVACION ||--o| CAMBIO_DESTINO_DERIVACION : nueva
```

La corrección anula el movimiento anterior, registra uno pendiente con el tipo correspondiente al nuevo destino y, si existía recepción, la elimina después de guardar sus datos en la auditoría. El flujo de recepción, visación y aprobación bloquea la misma derivación para coordinarse con la corrección. El nuevo movimiento tiene un identificador diferente para impedir que una bandeja abierta opere sobre un destino que ya cambió.

Hibernate crea la tabla cuando está habilitada la actualización de esquema. Para ambientes con DDL administrado, el cambio equivalente en MySQL es:

```sql
CREATE TABLE cambio_destino_derivacion (
    derivacion_nueva_id BIGINT NOT NULL PRIMARY KEY,
    derivacion_anterior_id BIGINT NOT NULL UNIQUE,
    rut_operador VARCHAR(20) NOT NULL,
    fecha DATETIME(6) NOT NULL,
    fecha_recepcion_anterior DATETIME(6),
    rut_recepcion_anterior INT,
    FOREIGN KEY (derivacion_nueva_id) REFERENCES derivacion (id),
    FOREIGN KEY (derivacion_anterior_id) REFERENCES derivacion (id)
);
```

Si el ambiente deshabilita la inicialización automática, registre el módulo `CAMBIAR DESTINO DERIVACION` en `modulos` antes de asignarlo.
