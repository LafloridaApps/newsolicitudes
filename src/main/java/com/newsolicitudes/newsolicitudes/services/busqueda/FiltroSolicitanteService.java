package com.newsolicitudes.newsolicitudes.services.busqueda;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.newsolicitudes.newsolicitudes.dto.FuncionarioDtoSearch;
import com.newsolicitudes.newsolicitudes.services.apifuncionario.ApiExtFuncionarioService;

@Service
public class FiltroSolicitanteService {
    private final ApiExtFuncionarioService funcionarios;

    public FiltroSolicitanteService(ApiExtFuncionarioService funcionarios) {
        this.funcionarios = funcionarios;
    }

    public List<Integer> resolver(String nombre, String rut) {
        Integer rutBuscado = normalizarRut(rut);
        if (nombre == null || nombre.isBlank()) {
            return rutBuscado == null ? null : List.of(rutBuscado);
        }
        var coincidencias = new LinkedHashSet<Integer>();
        int pagina = 0;
        int totalPaginas;
        do {
            var respuesta = funcionarios.buscarFuncionarioByNombre(nombre.strip(), pagina++);
            if (respuesta == null || respuesta.getFuncionarios() == null) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "No se pudo buscar el nombre del solicitante.");
            }
            respuesta.getFuncionarios().stream().map(FuncionarioDtoSearch::getRut).filter(Objects::nonNull)
                    .filter(r -> rutBuscado == null || rutBuscado.equals(r)).forEach(coincidencias::add);
            if (rutBuscado != null && !coincidencias.isEmpty()) {
                break;
            }
            totalPaginas = respuesta.getTotalPages();
        } while (pagina < totalPaginas);
        return List.copyOf(coincidencias);
    }

    private Integer normalizarRut(String rut) {
        if (rut == null || rut.isBlank()) {
            return null;
        }
        String normalizado = rut.strip().replace(".", "");
        if (!normalizado.matches("[0-9]{1,8}(?:-[0-9kK])?")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El RUT del solicitante no es válido.");
        }
        return Integer.valueOf(normalizado.split("-")[0]);
    }
}
