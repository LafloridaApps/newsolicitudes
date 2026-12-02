package com.newsolicitudes.newsolicitudes.services.storage;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
class ColaDocumentosRepository {

    record Archivo(String id, String ruta, String sha256) {}

    private static final RowMapper<Archivo> ARCHIVO = (row, index) ->
            new Archivo(row.getString("id"), row.getString("ruta"), row.getString("sha256"));

    private final JdbcTemplate jdbc;

    ColaDocumentosRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void registrar(Archivo archivo) {
        jdbc.update("INSERT INTO cola_documentos (id, ruta, sha256) VALUES (?, ?, ?)",
                archivo.id(), archivo.ruta(), archivo.sha256());
    }

    Optional<Archivo> buscar(String ruta) {
        return jdbc.query("""
                SELECT id, ruta, sha256 FROM cola_documentos
                WHERE ruta = ? ORDER BY creado DESC, id DESC LIMIT 1
                """, ARCHIVO, ruta).stream().findFirst();
    }

    List<Archivo> pendientes() {
        return jdbc.query("""
                SELECT id, ruta, sha256 FROM cola_documentos
                WHERE conflicto = FALSE ORDER BY creado, id LIMIT 50
                """, ARCHIVO);
    }

    void marcarConflicto(String id) {
        jdbc.update("UPDATE cola_documentos SET conflicto = TRUE WHERE id = ?", id);
    }

    void finalizar(String id) {
        jdbc.update("DELETE FROM cola_documentos WHERE id = ?", id);
    }
}
