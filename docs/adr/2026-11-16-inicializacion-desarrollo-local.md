# Inicialización explícita en publicaciones de desarrollo local

## Contexto

El nuevo flujo de `app-feriados/feriados-app/subir-desarrollo-local.sh` construye
y actualiza cinco servicios coordinados. Antes del reemplazo ejecuta candidatos
contra las bases configuradas en la VM. Los `ApplicationRunner` de solicitudes
completan autores y registran módulos/configuración al arrancar, por lo que una
prueba de disponibilidad podía escribir datos antes de aceptar la publicación.

## Decisión

Condicionar `ModuloSolicitudTercerosConfig` y `CeroPapelConfiguracionInicial` a
`app.inicializacion.habilitada`, con valor predeterminado `true`. El flujo de
desarrollo local pasa `false` tanto a los candidatos como al servicio definitivo.
También establece externamente Hibernate en `validate` y desactiva inicialización
SQL y migradores automáticos. No cambia el esquema ni contratos HTTP.

## Consecuencias

El comportamiento anterior se conserva en los entornos que no proporcionan la
propiedad. Desarrollo local requiere disponer previamente del esquema y los datos
de configuración; su publicación falla antes del reemplazo si el esquema no es
compatible. Agregar o migrar datos deja de ser un efecto implícito del despliegue.
La reversión recupera imágenes y configuración, sin intentar deshacer datos de
negocio. No hay DER ni DDL nuevos: este cambio solo controla inicialización.

## Validación

`InicializacionDeshabilitadaTest` comprueba que `false` no registra los tres
inicializadores y que la configuración predeterminada sí los registra. Las pruebas
del publicador simulan fallo previo y fallo parcial y comprueban preservación de
volúmenes, secretos externos y servicios ajenos.
