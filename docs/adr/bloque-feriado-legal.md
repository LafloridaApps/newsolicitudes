# Validación del bloque de feriado legal

La creación de solicitudes propias y por terceros consulta el saldo y el historial de feriado legal del funcionario. La validación conserva las excepciones del formulario y cuenta ambas fechas del bloque. El saldo se consulta sin participar en la transacción de escritura de la solicitud.

El servicio de funcionarios de Solicitudes expone `permiteDiasCorridos` a partir del contrato. El formulario usa ese campo para habilitar el modo corrido y aplicar la misma exención que el backend, incluso si el funcionario elige contar días hábiles. Los dos componentes deben publicarse juntos para que el formulario reciba el campo.
