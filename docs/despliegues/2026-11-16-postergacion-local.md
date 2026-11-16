# Postergaciones: desarrollo local

Versión: `qa-20261116-postergacion-r1`.
Destino: `desarrollo@server-app` (`192.168.122.65`).
Acceso: http://server-app/feriados/

Servicios publicados:

- `new-solicitudes-container`: `newsolicitudes:qa-20261116-postergacion-r1`.
- `app-feriados`: `image-app-feriados:qa-20261116-postergacion-r1`.

Las imágenes se construyeron dentro de la VM. Los registros, huellas de los paquetes, bases fijadas por digest, imágenes, configuración anterior protegida y resultados están en `/opt/qa-replica/postergacion-releases/qa-20261116-postergacion-r1/`. El registro del build de frontend permanece en `/opt/qa-replica/feriados-releases/qa-20261116-postergacion-r1/`.

Se conservaron los cambios previos del frontend. No se crearon commits ni tags. No se modificaron otros servicios, rutas Nginx ni esquema de datos.

## Validación

- Maven: 107 pruebas, 0 errores, 0 fallos y 2 omitidas.
- Frontend: compilación Vite y ESLint de los hooks modificados correctos.
- Pruebas específicas: derivación de postergación sin firma, firma con estado POSTERGADA y PDF retornado, motivo persistido, rechazo de repetición y recepción ajena, y nombres exactos del JSON externo.
- Candidatos ejecutados en puertos temporales y red existente; base temporal clonada para verificar el endpoint real de postergación sin cambiar solicitudes activas. Se comprobó POSTERGADA, derivación anterior DERIVADA, siguiente derivación PENDIENTE y ausencia de aprobación prematura. Se retiraron candidatos y base temporal.
- Después del despliegue: salud UP, frontend healthy, cero reinicios y sin errores de arranque. Versión pública correcta, cuatro recursos JS/CSS accesibles y listado público con estructura, paginación y totales válidos.

No se ejecutó una firma real contra la API externa. Esa validación requiere una cuenta habilitada y una solicitud de prueba. Las postergaciones históricas ya detenidas no se reenvían automáticamente.

## Reversión

Ejecutar en la VM:

```bash
sudo python3 /opt/qa-replica/postergacion-releases/qa-20261116-postergacion-r1/rollback.py
```

Restaura solo los dos servicios a estas imágenes:

- Backend: `newsolicitudes:qa-20261116-2c375b60-prod1`.
- Frontend: `image-app-feriados:qa-20261116-018ecc01-prod1`.

Después, comprobar `http://127.0.0.1:8081/actuator/health`, `http://server-app/feriados/version.json` y el listado de solicitudes. La configuración anterior se conserva con permisos restringidos porque contiene credenciales.

## Corrección del frontend: r2

El frontend r1 se construyó desde el main local `99b6188`, anterior al frontend `018ecc0` que ya estaba instalado. Esto omitió el panel de configuración CeroPapel y la grilla de solicitantes por terceros. Se actualizó la rama `codex/nueva-funcionalidad` mediante avance directo al tag `intranet-2026.11.13.1` (`018ecc018b20f8ae5284e1b0b2af6d55c934b385`), conservando los cambios pendientes y las postergaciones.

Frontend corregido: `image-app-feriados:qa-20261116-postergacion-r2`. El backend permanece en `newsolicitudes:qa-20261116-postergacion-r1`. La imagen r2 se construyó dentro de la VM y se probó en el puerto temporal 18091 antes de reemplazar exclusivamente el frontend.

Validaciones adicionales: imagen candidata con configuración CeroPapel, grilla de terceros y frase de postergación; endpoint de configuración accesible para usuario ya autorizado; listado de terceros con 10 nombres presentes de 26 resultados, y búsqueda filtrada por nombre correcta. No se modificaron permisos ni se activaron envíos CeroPapel. Se comprobó versión pública, recursos estáticos, frontend healthy y servicios sin reinicios después del despliegue.

Registros r2: `/opt/qa-replica/feriados-releases/qa-20261116-postergacion-r2/`.
Respaldo previo r2: `/opt/qa-replica/feriados-releases/compose.before-qa-20261116-postergacion-r2-20261116T155723Z.json`.

Para volver únicamente al frontend anterior a todos los cambios de esta tarea (sin postergaciones), usar dentro de la VM:

```bash
sudo bash /opt/qa-replica/feriados-releases/qa-20261116-postergacion-r2/release.sh deploy qa-20261116-018ecc01-prod1
```
