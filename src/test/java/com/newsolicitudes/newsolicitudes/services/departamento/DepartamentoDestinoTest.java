package com.newsolicitudes.newsolicitudes.services.departamento;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.newsolicitudes.newsolicitudes.dto.DepartamentoResponse;
import com.newsolicitudes.newsolicitudes.dto.FuncionarioResponseApi;
import com.newsolicitudes.newsolicitudes.exceptions.SolicitudException;
import com.newsolicitudes.newsolicitudes.repositories.SolicitudRepository;
import com.newsolicitudes.newsolicitudes.repositories.SubroganciaRepository;
import com.newsolicitudes.newsolicitudes.services.apiausencias.ApiAusenciasService;
import com.newsolicitudes.newsolicitudes.services.apidepartamento.ApiDepartamentoService;
import com.newsolicitudes.newsolicitudes.services.funcionario.FuncionarioService;

class DepartamentoDestinoTest {
    private final LocalDate fecha = LocalDate.of(2026, 11, 23);
    private final ApiDepartamentoService departamentos = mock(ApiDepartamentoService.class);
    private final ApiAusenciasService ausencias = mock(ApiAusenciasService.class);
    private final FuncionarioService funcionarios = mock(FuncionarioService.class);
    private final DepartamentoServiceImpl servicio = new DepartamentoServiceImpl(
            departamentos, ausencias, funcionarios, mock(SolicitudRepository.class), mock(SubroganciaRepository.class));

    @Test
    void saltaVariosNivelesSinJefeYLaJefaturaDelPropioSolicitante() {
        var inicial = departamento(1L, 2L, null);
        when(departamentos.obtenerDepartamento(2L)).thenReturn(departamento(2L, 3L, 0));
        when(departamentos.obtenerDepartamento(3L)).thenReturn(departamento(3L, 4L, 100));
        var destino = departamento(4L, null, 200);
        when(departamentos.obtenerDepartamento(4L)).thenReturn(destino);
        var jefe = new FuncionarioResponseApi();
        jefe.setRut(200);
        jefe.setIdent(1);
        when(funcionarios.getFuncionarioByRut(200)).thenReturn(jefe);
        when(ausencias.getAusenciasByRutAndFechas(200, 1, fecha, fecha)).thenReturn(List.of());

        assertSame(destino, servicio.getDepartamentoDestino(100, inicial, fecha, fecha));
    }

    @Test
    void rechazaSolicitudCuandoTodaLaJerarquiaCareceDeJefe() {
        var inicial = departamento(1L, 2L, null);
        when(departamentos.obtenerDepartamento(2L)).thenReturn(departamento(2L, null, null));

        assertThrows(SolicitudException.class, () -> servicio.getDepartamentoDestino(100, inicial, fecha, fecha));
        verifyNoInteractions(funcionarios);
    }

    @Test
    void detieneLaBusquedaSiLaJerarquiaTieneUnCiclo() {
        var inicial = departamento(1L, 2L, null);
        when(departamentos.obtenerDepartamento(2L)).thenReturn(departamento(2L, 1L, null));
        when(departamentos.obtenerDepartamento(1L)).thenReturn(inicial);

        assertThrows(SolicitudException.class, () -> servicio.getDepartamentoDestino(null, inicial, fecha, fecha));
        verifyNoInteractions(funcionarios);
    }

    private DepartamentoResponse departamento(long id, Long superior, Integer rutJefe) {
        var departamento = new DepartamentoResponse();
        departamento.setId(id);
        departamento.setIdDeptoSuperior(superior);
        departamento.setRutJefe(rutJefe);
        return departamento;
    }
}
