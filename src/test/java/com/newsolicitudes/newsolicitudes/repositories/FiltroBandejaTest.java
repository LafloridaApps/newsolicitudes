package com.newsolicitudes.newsolicitudes.repositories;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.Transactional;

import com.newsolicitudes.newsolicitudes.entities.Derivacion;
import com.newsolicitudes.newsolicitudes.entities.EntradaDerivacion;
import com.newsolicitudes.newsolicitudes.entities.Solicitud;

@SpringJUnitConfig(SolicitudAutorTest.Config.class)
@Transactional
class FiltroBandejaTest {
    @Autowired SolicitudRepository solicitudes;
    @Autowired DerivacionRepository derivaciones;
    @Autowired EntradaDerivacionRepository entradas;

    @Test
    void aplicaFiltrosAntesDePaginarYSoloSobreLasDerivacionesDelBuzon() {
        LocalDate fecha = LocalDate.of(2026, 12, 2);
        Derivacion sinLeer = derivacion(90L, 8L, 123, fecha);
        derivacion(8L, 90L, 123, fecha);
        Derivacion leida = derivacion(90L, 8L, 123, fecha);
        entradas.saveAndFlush(new EntradaDerivacion(leida, fecha, 234));
        derivacion(90L, 8L, 456, fecha);
        derivacion(90L, 8L, 123, fecha.minusYears(1));

        LocalDate inicioAnio = LocalDate.of(2026, 1, 1);
        LocalDate finAnio = inicioAnio.plusYears(1);
        var todas = derivaciones.filtrarBandeja(List.of(8L), false, inicioAnio, finAnio,
                fecha, fecha, true, List.of(123), PageRequest.of(0, 1));
        assertEquals(2, todas.getTotalElements());
        assertEquals(leida.getId(), todas.getContent().getFirst().getId());

        var noLeidas = derivaciones.filtrarBandeja(List.of(8L), true, inicioAnio, finAnio,
                fecha, fecha, true, List.of(123), PageRequest.of(0, 10));
        assertEquals(List.of(sinLeer.getId()), noLeidas.getContent().stream().map(Derivacion::getId).toList());
    }

    private Derivacion derivacion(Long origen, Long destino, int rut, LocalDate fecha) {
        Solicitud solicitud = new Solicitud();
        solicitud.setIdDepto(origen);
        solicitud.setRut(rut);
        solicitud.setFechaSolicitud(fecha);
        solicitud.setFechaInicio(fecha);
        solicitud.setFechaTermino(fecha);
        solicitudes.save(solicitud);

        Derivacion derivacion = new Derivacion();
        derivacion.setSolicitud(solicitud);
        derivacion.setIdDepto(destino);
        derivacion.setEstadoDerivacion(Derivacion.EstadoDerivacion.PENDIENTE);
        return derivaciones.saveAndFlush(derivacion);
    }
}
