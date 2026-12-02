package com.newsolicitudes.newsolicitudes.controllers;

import com.newsolicitudes.newsolicitudes.dto.FiltroBandeja;
import com.newsolicitudes.newsolicitudes.dto.PageSolicitudesResponse;
import com.newsolicitudes.newsolicitudes.exceptions.DerivacionExceptions;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.newsolicitudes.newsolicitudes.services.busqueda.FiltroSolicitanteService;
import com.newsolicitudes.newsolicitudes.services.derivacion.DerivacionService;
import com.newsolicitudes.newsolicitudes.services.noleidas.NoLeidasService;

@RestController
@RequestMapping("/solicitudes/derivacion")
@CrossOrigin(origins = "http://localhost:5173")
public class DerivacionController {

    private final DerivacionService derivacionService;
    private final NoLeidasService noLeidasService;
    private final FiltroSolicitanteService filtroSolicitante;

    public DerivacionController(DerivacionService derivacionService,
            NoLeidasService noLeidasService, FiltroSolicitanteService filtroSolicitante) {
        this.derivacionService = derivacionService;
        this.noLeidasService = noLeidasService;
        this.filtroSolicitante = filtroSolicitante;
    }

    @PostMapping("/derivar")
    public ResponseEntity<Object> createDerivacion(@RequestParam Long idDerivacion,
            @RequestParam Integer rut) {
        try {

            derivacionService.crearSiguienteDerivacion(idDerivacion, rut);
            Map<String, String> response = new HashMap<>();
            response.put("message", "Derivacion Creada con Exito");
            return ResponseEntity.ok(response);

        } catch (DerivacionExceptions e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }

    }

    @GetMapping("/departamento/{idDepto}/page/{pageNumber}")
    public ResponseEntity<Object> getDerivacionesByDeptoId(@RequestParam Integer rut, @PathVariable Long idDepto,
            @PathVariable int pageNumber, @RequestParam(required = false) Boolean noLeidas,
            @RequestParam(required = false) Integer anio, @RequestParam(required = false) Boolean subrogado,
            @RequestParam(required = false) String nombreSolicitante, @RequestParam(required = false) String rutSolicitante,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaTermino) {
        if (fechaInicio != null && fechaTermino != null && fechaTermino.isBefore(fechaInicio)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El rango de fechas no es válido.");
        }
        var filtro = new FiltroBandeja(fechaInicio, fechaTermino, filtroSolicitante.resolver(nombreSolicitante, rutSolicitante));
        PageSolicitudesResponse solicitudes = derivacionService.getDerivacionesByDeptoId(rut, idDepto, pageNumber,
                noLeidas, anio, subrogado, filtro);
        return ResponseEntity.ok(solicitudes);
    }

    @GetMapping("/no-leidas/{depto}")
    public Long getDerivaciones(@PathVariable Long depto) {

        return noLeidasService.cantidadNoLeidas(depto);

    }

}
