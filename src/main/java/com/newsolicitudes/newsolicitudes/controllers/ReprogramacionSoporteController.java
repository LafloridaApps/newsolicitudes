package com.newsolicitudes.newsolicitudes.controllers;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.newsolicitudes.newsolicitudes.services.ceropapel.ReprogramacionCeroPapelService;

import jakarta.validation.Valid;

@RestController
@Profile("ceropapel-pruebas")
@RequestMapping("/solicitudes/subrogancia/soporte")
public class ReprogramacionSoporteController {
    private final ReprogramacionCeroPapelService servicio;
    private final String clave;

    public ReprogramacionSoporteController(ReprogramacionCeroPapelService servicio,
            @Value("${CEROPAPEL_LLAVE_SOPORTE:}") String clave) {
        this.servicio = servicio;
        this.clave = clave;
    }

    @PutMapping("/{id}/reprogramar")
    public ReprogramacionCeroPapelService.Resultado reprogramar(@PathVariable Long id,
            @RequestHeader(value = "X-CeroPapel-Soporte", defaultValue = "") String llave,
            @Valid @RequestBody ReprogramacionCeroPapelService.Solicitud solicitud) {
        if (clave.isBlank() || !MessageDigest.isEqual(clave.getBytes(StandardCharsets.UTF_8),
                llave.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Credencial de soporte inválida.");
        }
        if (id <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identificador inválido.");
        }
        return servicio.reprogramar(id, solicitud);
    }
}
