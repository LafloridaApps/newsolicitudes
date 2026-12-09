package com.newsolicitudes.newsolicitudes.services.calculodias;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.Set;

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
        when(feriados.buscarFechas(VIERNES, LUNES)).thenReturn(Set.of(VIERNES));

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

    @Test
    void cuentaDiasHabilesCompletosEnFeriadosYMediasJornadasEnAdministrativos() {
        LocalDate navidad = LocalDate.of(2026, 12, 25);
        LocalDate inicio = navidad.minusDays(1);
        LocalDate fin = navidad.withDayOfMonth(31);
        SolicitudRequest solicitud = solicitud("FERIADO");
        solicitud.setFechaInicio(inicio);
        solicitud.setFechaFin(fin);
        when(feriados.buscarFechas(inicio, fin)).thenReturn(Set.of(navidad));

        assertEquals(5.0, calculadora.calcularDias(solicitud));
        solicitud.setDiasCorridos(true);
        assertEquals(8.0, calculadora.calcularDias(solicitud));

        solicitud.setTipoSolicitud("ADMINISTRATIVO");
        solicitud.setDiasCorridos(false);
        solicitud.setJornadaInicio("AM");
        solicitud.setJornadaTermino("PM");
        assertEquals(4.0, calculadora.calcularDias(solicitud));
    }

    @Test
    void buscaElDiaHabilAnteriorSiLaVisperaEsFinDeSemanaOFeriado() {
        SolicitudRequest solicitud = solicitud("ADMINISTRATIVO");
        solicitud.setJornadaInicio("AM");
        solicitud.setJornadaTermino("PM");
        LocalDate diaAntesNavidad = LocalDate.of(2022, 12, 23);
        LocalDate ultimoDeDiciembre = LocalDate.of(2022, 12, 31);
        solicitud.setFechaInicio(diaAntesNavidad);
        solicitud.setFechaFin(diaAntesNavidad);
        assertEquals(0.5, calculadora.calcularDias(solicitud));

        LocalDate diaAntesFinDeAnio = ultimoDeDiciembre.minusDays(2);
        when(feriados.buscarFechas(diaAntesFinDeAnio, ultimoDeDiciembre))
                .thenReturn(Set.of(ultimoDeDiciembre.minusDays(1)));
        solicitud.setFechaInicio(diaAntesFinDeAnio);
        solicitud.setFechaFin(diaAntesFinDeAnio);
        assertEquals(0.5, calculadora.calcularDias(solicitud));
    }

    @Test
    void cobraSoloLaMananaCuandoLaJornadaEspecialEsAdministrativa() {
        SolicitudRequest solicitud = solicitud("ADMINISTRATIVO");
        LocalDate mediaJornada = LocalDate.of(2026, 12, 24);
        solicitud.setFechaInicio(mediaJornada);
        solicitud.setFechaFin(mediaJornada);
        solicitud.setJornadaInicio("AM");
        solicitud.setJornadaTermino("PM");
        assertEquals(0.5, calculadora.calcularDias(solicitud));
        solicitud.setJornadaTermino("AM");
        assertEquals(0.5, calculadora.calcularDias(solicitud));
        solicitud.setJornadaInicio("PM");
        solicitud.setJornadaTermino("PM");
        assertEquals(0, calculadora.calcularDias(solicitud));

        solicitud.setFechaInicio(mediaJornada.minusDays(1));
        solicitud.setJornadaInicio("AM");
        solicitud.setJornadaTermino("AM");
        assertEquals(1.5, calculadora.calcularDias(solicitud));
    }

    private SolicitudRequest solicitud(String tipo) {
        SolicitudRequest solicitud = new SolicitudRequest();
        solicitud.setTipoSolicitud(tipo);
        solicitud.setFechaInicio(VIERNES);
        solicitud.setFechaFin(LUNES);
        return solicitud;
    }
}
