package com.newsolicitudes.newsolicitudes.services.postergacion;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import com.newsolicitudes.newsolicitudes.dto.*;
import com.newsolicitudes.newsolicitudes.entities.*;
import com.newsolicitudes.newsolicitudes.repositories.*;
import com.newsolicitudes.newsolicitudes.services.apidepartamento.ApiDepartamentoService;
import com.newsolicitudes.newsolicitudes.services.apifuncionario.ApiExtFuncionarioService;
import com.newsolicitudes.newsolicitudes.services.firmante.FirmanteService;
import com.newsolicitudes.newsolicitudes.services.mapper.PdfDtoMapper;

class PostergacionPdfMapperTest {
    private <T> T proxy(Class<T> type) {
        return mock(type, withSettings().mockMaker("mock-maker-proxy"));
    }

    @Test
    void mapeaMotivoPersistidoSoloParaPostergaciones() {
        var funcionarios = proxy(ApiExtFuncionarioService.class);
        var departamentos = proxy(ApiDepartamentoService.class);
        var firmante = proxy(FirmanteService.class);
        var subrogancias = proxy(SubroganciaRepository.class);
        var postergaciones = proxy(PostergacionRepository.class);
        var mapper = new PdfDtoMapper(funcionarios, departamentos, firmante, subrogancias, postergaciones);
        var solicitud = new Solicitud();
        solicitud.setId(1L);
        solicitud.setRut(100);
        solicitud.setIdDepto(10L);
        solicitud.setFechaInicio(LocalDate.of(2026, 12, 1));
        solicitud.setFechaTermino(LocalDate.of(2026, 12, 5));
        solicitud.setTipoSolicitud(Solicitud.TipoSolicitud.FERIADO);
        solicitud.setCantidadDias(5.0);
        var funcionario = new FuncionarioResponseApi();
        funcionario.setRut(100);
        funcionario.setIdent(1);
        funcionario.setGrado(1);
        var jefe = new FuncionarioResponseApi();
        jefe.setRut(200);
        var director = new FuncionarioResponseApi();
        director.setRut(300);
        var departamento = new DepartamentoResponse();
        departamento.setRutJefe(200);
        when(funcionarios.obtenerDetalleColaborador(100)).thenReturn(funcionario);
        when(funcionarios.obtenerDetalleColaborador(200)).thenReturn(jefe);
        when(funcionarios.obtenerDetalleColaborador(300)).thenReturn(director);
        when(departamentos.obtenerDepartamento(10L)).thenReturn(departamento);
        when(firmante.getRutFirmante(solicitud)).thenReturn(300);
        when(subrogancias.findFirstByJefeDepartamentoAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(any(),
                any(), any())).thenReturn(Optional.empty());
        solicitud.setEstado(Solicitud.EstadoSolicitud.APROBADA);
        assertNull(mapper.toPdfDto(solicitud).getEstadoPostergado());
        verifyNoInteractions(postergaciones);
        solicitud.setEstado(Solicitud.EstadoSolicitud.POSTERGADA);
        var postergacion = new Postergacion();
        postergacion.setGlosa("POSTERGADA POR RAZONES DE BUEN SERVICIO");
        when(postergaciones.findBySolicitud(solicitud)).thenReturn(Optional.of(postergacion));
        var dto = mapper.toPdfDto(solicitud);
        assertEquals(1, dto.getEstadoPostergado());
        assertEquals(postergacion.getGlosa(), dto.getPostergadoMensaje());
        assertEquals("300", dto.getRutDirector());
        assertEquals(1, dto.getTipoContrato());
        var jsonMapper = new tools.jackson.databind.ObjectMapper();
        assertEquals(1, jsonMapper.valueToTree(dto).get("tipoContrato").asInt());
        for (Integer regimen : java.util.List.of(11, 18, 20)) {
            funcionario.setIdent(regimen);
            funcionario.setTipoContrato("21.04.004.066");
            dto = mapper.toPdfDto(solicitud);
            assertEquals(2, jsonMapper.valueToTree(dto).get("tipoContrato").asInt());
            assertEquals(1, dto.getEstadoPostergado());
            solicitud.setEstado(Solicitud.EstadoSolicitud.APROBADA);
            assertEquals(2, mapper.toPdfDto(solicitud).getTipoContrato());
            solicitud.setEstado(Solicitud.EstadoSolicitud.POSTERGADA);
        }
        for (Integer invalido : java.util.Arrays.asList(null, 0, -1)) {
            funcionario.setIdent(invalido);
            assertThrows(com.newsolicitudes.newsolicitudes.exceptions.DocumentException.class,
                    () -> mapper.toPdfDto(solicitud));
        }
    }
}
