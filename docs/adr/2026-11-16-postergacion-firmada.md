# Postergación con tramitación y firma

Contexto: postergar detenía la derivación sin resolución firmada.

Decisión: conservar POSTERGADA como estado de la solicitud y usar las derivaciones existentes (PENDIENTE, DERIVADA y FINALIZADA) para representar su avance. Se reutiliza la jerarquía de visación y firma, incluidas las subrogancias. Postergar en una etapa de firma invoca directamente la firma; en visación crea la siguiente derivación. La aprobación técnica almacena al firmante y la URL del PDF devuelto, sin cambiar POSTERGADA por APROBADA.

El contrato externo añade exclusivamente para postergaciones `estadoPostergado: 1` y `PostergadoMensaje`, respetando mayúsculas. El motivo se conserva en Postergacion; la interfaz ofrece la frase POSTERGADA POR RAZONES DE BUEN SERVICIO y texto libre de hasta 255 caracteres. No hay DDL ni cambios de esquema.

Consecuencias: una postergación en trámite no tiene PDF; después de la firma se muestra mediante el enlace de PDF existente. Los casos históricos ya detenidos no se reenvían automáticamente. Se conserva el mecanismo transaccional de firma existente; un fallo externo propaga el error y revierte los cambios locales, pero la API externa no participa de la transacción de base de datos.
