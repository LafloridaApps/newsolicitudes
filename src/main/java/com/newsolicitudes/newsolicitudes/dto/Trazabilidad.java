package com.newsolicitudes.newsolicitudes.dto;

import java.time.LocalDate;

import com.newsolicitudes.newsolicitudes.entities.enums.EstadoTrazabilidad;

public record Trazabilidad(
        Long id,
        String fecha,
        String accion,
        String usuario,
        String departamento,
        EstadoTrazabilidad estado,
        String glosa,
        Recepcion recepcion,
        Firma firma) {

    public record Recepcion(boolean recepcionada, LocalDate fecha, String responsable) {
    }

    public record Firma(LocalDate fecha, String firmante, String titularSubrogado) {
    }
}
