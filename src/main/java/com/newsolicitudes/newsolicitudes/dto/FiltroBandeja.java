package com.newsolicitudes.newsolicitudes.dto;

import java.time.LocalDate;
import java.util.List;

public record FiltroBandeja(LocalDate fechaInicio, LocalDate fechaTermino, List<Integer> ruts) {
    public static final FiltroBandeja SIN_FILTRO = new FiltroBandeja(null, null, null);

    public FiltroBandeja {
        ruts = ruts == null ? null : List.copyOf(ruts);
    }

    public boolean activo() {
        return fechaInicio != null || fechaTermino != null || ruts != null;
    }
}
