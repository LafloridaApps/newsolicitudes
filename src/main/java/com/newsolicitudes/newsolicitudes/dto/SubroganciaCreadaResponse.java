package com.newsolicitudes.newsolicitudes.dto;

import java.time.Instant;

public record SubroganciaCreadaResponse(
        String message, Long id, String ceroPapelEstado, String ceroPapelDetalle,
        Long ceroPapelTareaId, Long ceroPapelSubroganciaId, Long ceroPapelPerfilId,
        ConsultaCeroPapel ceroPapelConsulta) {

    public record ConsultaCeroPapel(Instant consultadaEn, String referencia, String estadoProgramacion, String modo,
            Long subroganciaId, String fechaInicio, String fechaFin, String fechaInicioReal, String fechaTerminoReal,
            String motivo) {}
}
