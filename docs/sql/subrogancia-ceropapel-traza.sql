CREATE TABLE IF NOT EXISTS subrogancia_ceropapel_traza (
    id BIGINT NOT NULL AUTO_INCREMENT,
    subrogancia_id BIGINT NOT NULL,
    registrada_en TIMESTAMP(6) NOT NULL,
    operacion_id VARCHAR(36) NOT NULL,
    llamada_id VARCHAR(36),
    origen VARCHAR(32) NOT NULL,
    etapa VARCHAR(64) NOT NULL,
    resultado VARCHAR(32) NOT NULL,
    codigo VARCHAR(64),
    estado_http INT,
    duracion_ms BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT fk_traza_ceropapel_subrogancia FOREIGN KEY (subrogancia_id)
        REFERENCES subrogancia (id) ON DELETE CASCADE,
    INDEX ix_traza_ceropapel_subrogancia_id (subrogancia_id, id)
);
