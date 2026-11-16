# Tipo de contrato explícito en firma

Cambio: `PdfDto.tipoContrato` numérico calculado a partir de `FuncionarioResponseApi.ident`, con la misma clasificación contractual que ya utiliza el sistema. Régimen 1 se envía como 1 (Planta/Contrata); otros regímenes positivos se envían como 2 (Honorarios). No se usa un valor predeterminado. Si falta el régimen o no es válido, se impide la firma con un error controlado.

Aplica a la firma de aprobación y postergación, incluida la reparación de URL, porque comparten PdfDtoMapper. Se mantienen los campos de postergación y el contenido de escalafon. No hay cambios de frontend, base de datos ni permisos.

Validación local: suite Maven con 109 pruebas, 0 fallos, 0 errores y 2 omitidas. El test del mapper comprueba el JSON numérico, los regímenes 1, 11, 18 y 20, y el rechazo de nulo, cero y negativo.

Versión de backend preparada: `newsolicitudes:qa-20261116-a4ed3cc-contrato1`.
Destino: `server-app` / `192.168.122.65`.
Registros y respaldo protegido: `/opt/qa-replica/postergacion-releases/qa-20261116-a4ed3cc-contrato1/`.

Para revertir solo el backend, ejecutar en la VM:

```bash
sudo python3 /opt/qa-replica/postergacion-releases/qa-20261116-a4ed3cc-contrato1/rollback.py
```

La versión anterior se registra en `previous-images.json`. El frontend conserva la versión instalada `image-app-feriados:qa-20261116-162939-ac924a24bff7`.

No se ejecutan firmas reales de solicitudes contra el proveedor externo durante esta validación.

Despliegue completado y verificado: backend UP, listado público con paginación y totales válidos, cuatro recursos del frontend accesibles, cero reinicios y frontend en su imagen anterior. La prueba candidata se ejecutó en puerto temporal con una base clonada; se verificó el flujo de postergación sin firma prematura y se eliminaron contenedor, base y copia temporal.

Imagen anterior del backend: `image-newsolicitudes:qa-20261116-162939-ac924a24bff7`.
Imagen nueva: `sha256:d432031560814f6ab432dfc45c8b6dd9f32cf37f981f68c8b1fcb911e195a1dd`.
