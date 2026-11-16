package com.newsolicitudes.newsolicitudes.services.postergacion;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import com.newsolicitudes.newsolicitudes.dto.PdfDto;
import com.newsolicitudes.newsolicitudes.exceptions.SolicitudException;
import com.newsolicitudes.newsolicitudes.entities.*;
import com.newsolicitudes.newsolicitudes.repositories.*;
import com.newsolicitudes.newsolicitudes.services.aprobacion.AprobacionService;
import com.newsolicitudes.newsolicitudes.services.derivacion.DerivacionService;

class PostergacionFlujoTest {
    private final PostergacionRepository postergaciones = mock(PostergacionRepository.class,
            withSettings().mockMaker("mock-maker-proxy"));
    private final SolicitudRepository solicitudes = mock(SolicitudRepository.class,
            withSettings().mockMaker("mock-maker-proxy"));
    private final DerivacionService derivaciones = mock(DerivacionService.class,
            withSettings().mockMaker("mock-maker-proxy"));
    private final AprobacionService aprobaciones = mock(AprobacionService.class,
            withSettings().mockMaker("mock-maker-proxy"));
    private final PostergacionServiceImpl servicio = new PostergacionServiceImpl(
            postergaciones, solicitudes, derivaciones, aprobaciones);

    private Solicitud solicitud(Derivacion.TipoDerivacion tipo) {
        var solicitud = new Solicitud();
        solicitud.setId(1L);
        solicitud.setEstado(Solicitud.EstadoSolicitud.PENDIENTE);
        var derivacion = new Derivacion();
        derivacion.setId(2L);
        derivacion.setTipo(tipo);
        derivacion.setSolicitud(solicitud);
        derivacion.setEstadoDerivacion(Derivacion.EstadoDerivacion.PENDIENTE);
        var entrada = new EntradaDerivacion();
        entrada.setRut(100);
        derivacion.setEntrada(entrada);
        solicitud.setDerivaciones(List.of(derivacion));
        when(solicitudes.findById(1L)).thenReturn(Optional.of(solicitud));
        return solicitud;
    }

    @Test
    void jefaturaDerivaSinCerrarNiFirmar() {
        var solicitud = solicitud(Derivacion.TipoDerivacion.VISACION);
        servicio.createPostergacion(1L, "  POSTERGADA POR RAZONES DE BUEN SERVICIO  ", 100);
        assertEquals(Solicitud.EstadoSolicitud.POSTERGADA, solicitud.getEstado());
        verify(derivaciones).crearSiguienteDerivacion(2L, 100);
        verifyNoInteractions(aprobaciones);
        verify(postergaciones).save(argThat(p -> p.getGlosa().equals("POSTERGADA POR RAZONES DE BUEN SERVICIO")));
    }

    @Test
    void firmanteFinalFirmaLaPostergacion() {
        var solicitud = solicitud(Derivacion.TipoDerivacion.FIRMA);
        servicio.createPostergacion(1L, "Buen servicio", 100);
        assertEquals(Solicitud.EstadoSolicitud.POSTERGADA, solicitud.getEstado());
        verify(aprobaciones)
                .aprobarSolicitud(argThat(r -> r.getIdDerivacion().equals(2L) && r.getAprobadoPor().equals(100)));
        verifyNoInteractions(derivaciones);
    }

    @Test
    void noPermitePostergarSinRecepcionNiRepetirPostergacion() {
        var solicitud = solicitud(Derivacion.TipoDerivacion.VISACION);
        assertThrows(SolicitudException.class, () -> servicio.createPostergacion(1L, "Motivo", 200));
        solicitud.setEstado(Solicitud.EstadoSolicitud.POSTERGADA);
        assertThrows(SolicitudException.class, () -> servicio.createPostergacion(1L, "Motivo", 100));
        verifyNoInteractions(derivaciones, aprobaciones, postergaciones);
    }

    @Test
    void contratoFirmaConservaMayusculaYOmiteCamposParaSolicitudNormal() throws Exception {
        var mapper = new ObjectMapper();
        var dto = PdfDto.builder().idSol(1L).build();
        assertFalse(mapper.valueToTree(dto).has("estadoPostergado"));
        dto.setEstadoPostergado(1);
        dto.setPostergadoMensaje("Buen servicio");
        var json = mapper.readTree(mapper.writeValueAsString(dto));
        assertEquals(1, json.get("estadoPostergado").asInt());
        assertTrue(json.get("PostergadoMensaje").isString());
        assertEquals("Buen servicio", json.get("PostergadoMensaje").asString());
        assertFalse(json.has("postergadoMensaje"));
    }
}
