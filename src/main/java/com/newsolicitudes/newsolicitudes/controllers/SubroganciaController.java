package com.newsolicitudes.newsolicitudes.controllers;

import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.newsolicitudes.newsolicitudes.dto.SearchSubroganciResponse;
import com.newsolicitudes.newsolicitudes.dto.BuzonSubrogado;
import com.newsolicitudes.newsolicitudes.dto.SubroganciaRequest;
import com.newsolicitudes.newsolicitudes.services.searchsubrogancia.SubroganciasSearch;
import com.newsolicitudes.newsolicitudes.services.subrogancia.SubroganciaService;

import com.newsolicitudes.newsolicitudes.services.ceropapel.CeroPapelSubroganciaService;
import com.newsolicitudes.newsolicitudes.dto.SubroganciaCreadaResponse;
import com.newsolicitudes.newsolicitudes.services.ceropapel.CancelacionCeroPapelService;
import com.newsolicitudes.newsolicitudes.services.departamento.PermisoAsociacionDepartamentoService;
import java.util.List;
import java.util.Set;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/solicitudes/subrogancia")
@CrossOrigin(origins = "http://localhost:5173")
public class SubroganciaController {

    private final SubroganciaService subroganciaService;
    private final SubroganciasSearch subroganciasSearch;
    private final CeroPapelSubroganciaService ceroPapel;
    private final CancelacionCeroPapelService cancelaciones;
    private final PermisoAsociacionDepartamentoService sesiones;

    public SubroganciaController(SubroganciaService subroganciaService, SubroganciasSearch subroganciasSearch,
            CeroPapelSubroganciaService ceroPapel,
            CancelacionCeroPapelService cancelaciones,
            PermisoAsociacionDepartamentoService sesiones) {
        this.subroganciaService = subroganciaService;
        this.subroganciasSearch = subroganciasSearch;
        this.ceroPapel = ceroPapel;
        this.cancelaciones = cancelaciones;
        this.sesiones = sesiones;
    }

    @PostMapping("/create")
    public ResponseEntity<Object> createSubrogancia(@RequestBody SubroganciaRequest request) {
        Long id = subroganciaService.createSubrogancia(request, request.getFechaInicio(), request.getFechaFin(),
                request.getIdDepto());
        return ResponseEntity.ok(resultado(id));
    }

    private SubroganciaCreadaResponse resultado(Long id) {
        var registro = ceroPapel.consultarRegistro(id);
        return new SubroganciaCreadaResponse(
                "Subrogancia guardada localmente", id,
                registro.getCeroPapelEstado(), registro.getCeroPapelDetalle(),
                registro.getCeroPapelTareaId(), registro.getCeroPapelSubroganciaId(), registro.getCeroPapelPerfilId(),
                ceroPapel.verificarAltaManual(registro));
    }

    @GetMapping("/{id}/perfiles-ceropapel")
    public Object consultarPerfiles(@PathVariable Long id) {
        return ceroPapel.consultarOpciones(id);
    }

    public record ConfirmarPerfilRequest(Long perfilId) {
    }

    @PostMapping("/{id}/perfil-ceropapel")
    public Object confirmarPerfil(@PathVariable Long id, @RequestBody ConfirmarPerfilRequest request) {
        ceroPapel.confirmarPerfil(id, request.perfilId());
        return resultado(id);
    }

    @GetMapping("/buzones-activos")
    public List<BuzonSubrogado> buscarBuzonesActivos(@RequestParam Integer rut) {
        if (rut <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "RUT inválido.");
        }
        return subroganciaService.buscarBuzonesActivos(rut);
    }

    @GetMapping("/search")
    public ResponseEntity<Object> buscarSubrogancia(@RequestParam(required = false) Integer rutJefe,
            @RequestParam(required = false) Integer subrogante,
            @RequestParam(required = false) Long idDepto) {

        List<SearchSubroganciResponse> subrogancias = subroganciasSearch.buscarSubrogancia(rutJefe, subrogante,
                idDepto);
        return ResponseEntity.status(HttpStatus.OK).body(subrogancias);

    }

    public record PaginaSubrogancias(List<SearchSubroganciResponse> registros, int pagina, int tamano,
            long totalRegistros, int totalPaginas) {}

    @GetMapping("/search/pagina")
    public PaginaSubrogancias buscarPagina(@RequestParam(required = false) Integer rutJefe,
            @RequestParam(required = false) Integer subrogante, @RequestParam(required = false) Long idDepto,
            @RequestParam(defaultValue = "0") int pagina, @RequestParam(defaultValue = "10") int tamano) {
        if (pagina < 0 || tamano < 1 || tamano > 50 || (long) pagina * tamano > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La página o su tamaño no son válidos.");
        }
        var orden = Sort.by(Sort.Direction.DESC, "fechaFin", "id");
        var resultado = subroganciasSearch.buscarPagina(rutJefe, subrogante, idDepto, PageRequest.of(pagina, tamano, orden));
        return new PaginaSubrogancias(resultado.getContent(), resultado.getNumber(), resultado.getSize(),
                resultado.getTotalElements(), resultado.getTotalPages());
    }

    @DeleteMapping("/{id}/delete")
    public CancelacionCeroPapelService.Resultado deleteSubroganciaById(
            @PathVariable Long id, HttpServletRequest request) {
        if (id <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identificador inválido.");
        if (!sesiones.tieneModulo(request, Set.of("RRHH"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No tiene permiso para eliminar subrogancias.");
        }
        return cancelaciones.eliminar(id);
    }
}
