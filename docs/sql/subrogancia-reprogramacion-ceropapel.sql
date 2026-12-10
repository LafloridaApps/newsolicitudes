-- Ejecutar en la base de Solicitudes antes de desplegar con ddl-auto=validate.
-- Añade solo las columnas ausentes. Las filas existentes conservan sus datos.
SELECT GROUP_CONCAT(
    CONCAT('ADD COLUMN ', definicion.nombre, ' ', definicion.tipo, ' NULL')
    ORDER BY definicion.orden SEPARATOR ', '
) INTO @reprogramacion_columnas
FROM (
    SELECT 1 AS orden, 'cero_papel_reprogramacion_id' AS nombre, 'VARCHAR(255)' AS tipo
    UNION ALL SELECT 2, 'cero_papel_reprogramacion_rut', 'INT'
    UNION ALL SELECT 3, 'cero_papel_reprogramacion_inicio', 'DATE'
    UNION ALL SELECT 4, 'cero_papel_reprogramacion_fin', 'DATE'
) AS definicion
LEFT JOIN information_schema.columns AS columna
    ON columna.table_schema = DATABASE()
    AND columna.table_name = 'subrogancia'
    AND columna.column_name = definicion.nombre
WHERE columna.column_name IS NULL;

SET @reprogramacion_ddl = IF(
    @reprogramacion_columnas IS NULL,
    'SELECT ''Las columnas de reprogramación ya existen'' AS resultado',
    CONCAT('ALTER TABLE subrogancia ', @reprogramacion_columnas)
);
PREPARE reprogramacion FROM @reprogramacion_ddl;
EXECUTE reprogramacion;
DEALLOCATE PREPARE reprogramacion;
