# Cómputo de días corridos por solicitud

## Contexto

El formulario y el backend calculan los días consumidos. El backend vuelve a calcularlos cuando se editan las fechas de una solicitud existente.

## Decisión

El contrato de creación admite el booleano opcional `diasCorridos`. La solicitud guarda el modo en `solicitud.dias_corridos` con valor predeterminado `false`. El cálculo en modo corrido incluye ambas fechas, sábados, domingos y festivos. Los permisos administrativos conservan los ajustes de media jornada.

## Consecuencias

Las solicitudes existentes siguen usando días hábiles. Cada edición de fechas reutiliza el modo guardado. La configuración vigente de Hibernate crea la columna aditiva con su valor predeterminado. El frontend y el backend deben publicarse juntos para que el cálculo mostrado coincida con el guardado.
