package com.newsolicitudes.newsolicitudes.dto;

public record SubroganciaCreadaResponse(
        String message, Long id, String ceroPapelEstado, String ceroPapelDetalle,
        Long ceroPapelTareaId, Long ceroPapelSubroganciaId) {}
