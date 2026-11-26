CREATE TABLE IF NOT EXISTS cola_documentos (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    ruta VARCHAR(1024) COLLATE utf8mb4_bin NOT NULL,
    sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    creado TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    conflicto BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (id),
    INDEX idx_cola_pendientes (conflicto, creado, id),
    INDEX idx_cola_ruta (ruta(255), creado, id)
) ENGINE=InnoDB DEFAULT CHARACTER SET=utf8mb4;
