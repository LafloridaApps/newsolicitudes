package com.newsolicitudes.newsolicitudes.services.calculodias;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.newsolicitudes.newsolicitudes.dto.SolicitudRequest;
import com.newsolicitudes.newsolicitudes.exceptions.SolicitudException;
import com.newsolicitudes.newsolicitudes.repositories.FeriadoRepository;

class CalculadoraDiasServiceTest {

    private static final LocalDate VIERNES = LocalDate.of(2026, 9, 18);
    private static final LocalDate LUNES = VIERNES.plusDays(3);

    private final FeriadoRepository feriados = mock(FeriadoRepository.class);
    private final CalculadoraDiasService calculadora = new CalculadoraDiasService(feriados);

    @Test
    void cuentaAmbosExtremosIncluidosFestivosYFinesDeSemana() {
        SolicitudRequest solicitud = solicitud("FERIADO");
        solicitud.setDiasCorridos(true);

        assertEquals(4.0, calculadora.calcularDias(solicitud));
        verifyNoInteractions(feriados);
    }

    @Test
    void mantieneElCalculoHabilPorDefecto() {
        when(feriados.existsByFecha(VIERNES)).thenReturn(true);

        assertEquals(1.0, calculadora.calcularDias(solicitud("FERIADO")));
    }

    @Test
    void conservaLasMediasJornadasEnDiasCorridos() {
        SolicitudRequest solicitud = solicitud("ADMINISTRATIVO");
        solicitud.setDiasCorridos(true);
        solicitud.setJornadaInicio("PM");
        solicitud.setJornadaTermino("AM");

        assertEquals(3.0, calculadora.calcularDias(solicitud));
        solicitud.setFechaFin(VIERNES);
        solicitud.setJornadaTermino("PM");
        assertEquals(0.5, calculadora.calcularDias(solicitud));
        verifyNoInteractions(feriados);
    }

    @Test
    void rechazaUnRangoInvertidoEnDiasCorridos() {
        SolicitudRequest solicitud = solicitud("FERIADO");
        solicitud.setDiasCorridos(true);
        solicitud.setFechaInicio(LUNES.plusDays(1));

        assertThrows(SolicitudException.class, () -> calculadora.calcularDias(solicitud));
    }

    private SolicitudRequest solicitud(String tipo) {
        SolicitudRequest solicitud = new SolicitudRequest();
        solicitud.setTipoSolicitud(tipo);
        solicitud.setFechaInicio(VIERNES);
        solicitud.setFechaFin(LUNES);
        return solicitud;
    }
}
