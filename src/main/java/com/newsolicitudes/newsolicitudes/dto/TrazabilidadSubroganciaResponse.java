package com.newsolicitudes.newsolicitudes.dto;

import java.time.Instant;
import java.util.List;

public record TrazabilidadSubroganciaResponse(Long registroLocal, String estado, Long tarea,
        Long subroganciaRemota, int pagina, int totalPaginas, List<Evento> eventos) {
    public TrazabilidadSubroganciaResponse {
        eventos = List.copyOf(eventos);
    }

    public record Evento(Long id, Instant registradaEn, String operacionId, String llamadaId, String origen,
            String etapa, String resultado, String codigo, Integer estadoHttp, Long duracionMs) {}
}
