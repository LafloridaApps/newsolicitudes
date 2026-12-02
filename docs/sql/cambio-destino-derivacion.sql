CREATE TABLE IF NOT EXISTS cambio_destino_derivacion (
    derivacion_nueva_id BIGINT NOT NULL PRIMARY KEY,
    derivacion_anterior_id BIGINT NOT NULL UNIQUE,
    rut_operador VARCHAR(20) NOT NULL,
    fecha DATETIME(6) NOT NULL,
    fecha_recepcion_anterior DATETIME(6),
    rut_recepcion_anterior INT,
    FOREIGN KEY (derivacion_nueva_id) REFERENCES derivacion (id),
    FOREIGN KEY (derivacion_anterior_id) REFERENCES derivacion (id)
);

INSERT INTO modulos (nombre)
SELECT 'CAMBIAR DESTINO DERIVACION'
WHERE NOT EXISTS (SELECT 1 FROM modulos WHERE nombre = 'CAMBIAR DESTINO DERIVACION');
