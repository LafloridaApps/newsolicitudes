package com.newsolicitudes.newsolicitudes.controllers;

import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.newsolicitudes.newsolicitudes.repositories.UsuarioRepository;
import com.newsolicitudes.newsolicitudes.services.departamento.PermisoAsociacionDepartamentoService;
import com.newsolicitudes.newsolicitudes.services.derivacion.CambioDestinoDerivacionService;
import com.newsolicitudes.newsolicitudes.services.derivacion.CambioDestinoDerivacionService.Opciones;
import com.newsolicitudes.newsolicitudes.services.derivacion.CambioDestinoDerivacionService.Peticion;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;

@RestController
@Validated
@RequestMapping("/solicitudes/{solicitudId}/cambio-destino")
public class CambioDestinoDerivacionController {
    private final CambioDestinoDerivacionService servicio;
    private final PermisoAsociacionDepartamentoService autenticacion;
    private final UsuarioRepository usuarios;

    public CambioDestinoDerivacionController(CambioDestinoDerivacionService servicio,
            PermisoAsociacionDepartamentoService autenticacion, UsuarioRepository usuarios) {
        this.servicio = servicio;
        this.autenticacion = autenticacion;
        this.usuarios = usuarios;
    }

    @GetMapping
    public Opciones opciones(@PathVariable @Positive Long solicitudId, HttpServletRequest request) {
        exigirPermiso(request);
        return servicio.opciones(solicitudId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cambiar(@PathVariable @Positive Long solicitudId, @Valid @RequestBody Peticion peticion,
            @RequestHeader("X-Cambio-Destino") String accion, HttpServletRequest request) {
        if (!"1".equals(accion)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Petición de cambio de destino no válida.");
        }
        servicio.cambiar(solicitudId, peticion, exigirPermiso(request));
    }

    private String exigirPermiso(HttpServletRequest request) {
        String rut = autenticacion.obtenerRutAutenticado(request);
        boolean autorizado = usuarios.findByRut(rut).stream().flatMap(usuario -> usuario.getModulos().stream())
                .anyMatch(modulo -> CambioDestinoDerivacionService.PERMISO.equals(modulo.getNombre()));
        if (!autorizado) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No tiene permiso para cambiar el destino.");
        }
        return rut;
    }
}
