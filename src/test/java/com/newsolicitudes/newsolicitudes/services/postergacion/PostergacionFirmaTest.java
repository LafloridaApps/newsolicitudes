package com.newsolicitudes.newsolicitudes.services.postergacion;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import com.newsolicitudes.newsolicitudes.config.AppProperties;
import com.newsolicitudes.newsolicitudes.dto.*;
import com.newsolicitudes.newsolicitudes.entities.*;
import com.newsolicitudes.newsolicitudes.repositories.*;
import com.newsolicitudes.newsolicitudes.services.aprobacion.AprobacionServiceImpl;
import com.newsolicitudes.newsolicitudes.services.departamento.DepartamentoService;
import com.newsolicitudes.newsolicitudes.services.firma.FirmaService;
import com.newsolicitudes.newsolicitudes.services.funcionario.FuncionarioService;
import com.newsolicitudes.newsolicitudes.services.mapper.PdfDtoMapper;
import com.newsolicitudes.newsolicitudes.services.notificacion.NotificacionService;

class PostergacionFirmaTest {
    private <T> T proxy(Class<T> type) {
        return mock(type, withSettings().mockMaker("mock-maker-proxy"));
    }

    @Test
    void firmaConservaPostergadaYGuardaPdfDevuelto() {
        var aprobaciones = proxy(AprobacionRepository.class);
        var solicitudes = proxy(SolicitudRepository.class);
        var derivaciones = proxy(DerivacionRepository.class);
        var firma = proxy(FirmaService.class);
        var funcionarios = proxy(FuncionarioService.class);
        var pdf = PdfDto.builder().idSol(1L).build();
        pdf.setEstadoPostergado(1);
        pdf.setPostergadoMensaje("Buen servicio");
        var mapper = new PdfDtoMapper(null, null, null, null, null) {
            @Override
            public PdfDto toPdfDto(Solicitud solicitud) {
                return pdf;
            }
        };
        var servicio = new AprobacionServiceImpl(aprobaciones, solicitudes, derivaciones,
                proxy(VisacionRepository.class), proxy(DepartamentoService.class),
                proxy(SubroganciaRepository.class), mapper, firma, funcionarios,
                proxy(NotificacionService.class), new AppProperties());
        var solicitud = new Solicitud();
        solicitud.setId(1L);
        solicitud.setRut(100);
        solicitud.setEstado(Solicitud.EstadoSolicitud.POSTERGADA);
        solicitud.setFechaInicio(LocalDate.of(2026, 12, 1));
        solicitud.setFechaTermino(LocalDate.of(2026, 12, 5));
        var derivacion = new Derivacion();
        derivacion.setId(2L);
        derivacion.setSolicitud(solicitud);
        derivacion.setTipo(Derivacion.TipoDerivacion.FIRMA);
        derivacion.setEstadoDerivacion(Derivacion.EstadoDerivacion.PENDIENTE);
        var entrada = new EntradaDerivacion();
        entrada.setRut(200);
        derivacion.setEntrada(entrada);
        when(derivaciones.bloquearPorId(2L)).thenReturn(java.util.Optional.of(derivacion));
        when(firma.firmarPdf(pdf)).thenReturn("https://firma.example/postergada.pdf");
        when(funcionarios.getFuncionarioByRut(100)).thenReturn(new FuncionarioResponseApi());
        var request = new AprobacionRequest();
        request.setIdDerivacion(2L);
        request.setAprobadoPor(200);
        servicio.aprobarSolicitud(request);
        assertEquals(Solicitud.EstadoSolicitud.POSTERGADA, solicitud.getEstado());
        assertEquals(Derivacion.EstadoDerivacion.FINALIZADA, derivacion.getEstadoDerivacion());
        verify(aprobaciones, times(2)).save(argThat(a -> a.getRut().equals(200)
                && "https://firma.example/postergada.pdf".equals(a.getUrlPdf())));
        verify(firma).firmarPdf(argThat(enviado -> Integer.valueOf(1).equals(enviado.getEstadoPostergado())
                && "Buen servicio".equals(enviado.getPostergadoMensaje())));
    }
}
