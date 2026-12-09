package com.newsolicitudes.newsolicitudes.controllers;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import com.newsolicitudes.newsolicitudes.dto.TrazabilidadSubroganciaResponse;
import com.newsolicitudes.newsolicitudes.repositories.UsuarioRepository;
import com.newsolicitudes.newsolicitudes.services.ceropapel.ConfiguracionCeroPapelService;
import com.newsolicitudes.newsolicitudes.services.ceropapel.TrazabilidadCeroPapelService;
import com.newsolicitudes.newsolicitudes.services.departamento.PermisoAsociacionDepartamentoService;

@RestController
@RequestMapping("/solicitudes/subrogancia")
public class TrazabilidadCeroPapelController {
    private final TrazabilidadCeroPapelService trazabilidad;
    private final PermisoAsociacionDepartamentoService sesiones;
    private final UsuarioRepository usuarios;

    public TrazabilidadCeroPapelController(TrazabilidadCeroPapelService trazabilidad,
            PermisoAsociacionDepartamentoService sesiones, UsuarioRepository usuarios) {
        this.trazabilidad = trazabilidad;
        this.sesiones = sesiones;
        this.usuarios = usuarios;
    }

    @GetMapping("/{id}/traza-ceropapel")
    public ResponseEntity<TrazabilidadSubroganciaResponse> consultar(@PathVariable Long id,
            @RequestParam(defaultValue = "0") int pagina, HttpServletRequest request) {
        if (id <= 0 || pagina < 0 || (long) pagina * TrazabilidadCeroPapelService.TAMANO > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identificador o página inválidos.");
        }
        String rut = sesiones.obtenerRutAutenticado(request);
        boolean autorizada = usuarios.findByRut(rut).stream().flatMap(usuario -> usuario.getModulos().stream())
                .anyMatch(modulo -> "RRHH".equals(modulo.getNombre())
                        || ConfiguracionCeroPapelService.MODULO.equals(modulo.getNombre()));
        if (!autorizada) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No tiene permiso para consultar la trazabilidad.");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(trazabilidad.consultar(id, pagina));
    }
}
