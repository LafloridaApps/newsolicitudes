# Datos históricos de Mis solicitudes

El listado paginado incorpora recepción y firma como datos independientes. La recepción proviene de la entrada de la derivación y la firma proviene de la aprobación guardada. La titularidad se muestra cuando el firmante coincide con una subrogancia registrada para el departamento y el día de aprobación, con un único titular identificable.

La API conserva las propiedades de trazabilidad existentes y agrega los campos de recepción y firma, además de eventos para la anulación solicitada y la anulación resuelta. Las lecturas de persistencia se agrupan por página. Los nombres se reutilizan dentro de cada respuesta. Los registros almacenan fechas con precisión de día. La solución usa las tablas existentes.
