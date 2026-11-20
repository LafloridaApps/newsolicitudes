package com.newsolicitudes.newsolicitudes.services.derivacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import com.newsolicitudes.newsolicitudes.dto.DepartamentoResponse;
import com.newsolicitudes.newsolicitudes.entities.Derivacion;
import com.newsolicitudes.newsolicitudes.entities.Derivacion.EstadoDerivacion;
import com.newsolicitudes.newsolicitudes.entities.Derivacion.TipoDerivacion;
import com.newsolicitudes.newsolicitudes.exceptions.DerivacionExceptions;
import com.newsolicitudes.newsolicitudes.repositories.DerivacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.SubroganciaRepository;

class DerivacionContratoTest {
    @Test
    void subdireccionYDireccionSonFirmantesSinConsultarContrato() {
        var subrogancias = mock(SubroganciaRepository.class, withSettings().mockMaker("mock-maker-proxy"));
        var servicio = new DerivacionServiceImpl(null, null, null, subrogancias, null, null, null, null, null, null, null);
        var hoy = LocalDate.of(2026, 11, 4);
        when(subrogancias.findBySubroganteAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(200, hoy, hoy))
                .thenReturn(List.of());
        when(subrogancias.findByJefeDepartamentoAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(200, hoy, hoy))
                .thenReturn(List.of());
        var destino = new DepartamentoResponse();
        destino.setNivelDepartamento("SUBDIRECCION"); destino.setRutJefe(200);
        assertEquals(TipoDerivacion.FIRMA,
                ReflectionTestUtils.invokeMethod(servicio, "determinaTipoDerivacionFinal", destino, hoy));
        destino.setNivelDepartamento("DIRECCION");
        assertEquals(TipoDerivacion.FIRMA,
                ReflectionTestUtils.invokeMethod(servicio, "determinaTipoDerivacionFinal", destino, hoy));
    }

    @Test
    void rechazaDerivarUnaFirmaPendienteOVisacionYaProcesada() {
        var repositorio = mock(DerivacionRepository.class, withSettings().mockMaker("mock-maker-proxy"));
        var servicio = new DerivacionServiceImpl(repositorio, null, null, null, null, null, null, null, null, null, null);
        var firma = new Derivacion();
        firma.setTipo(TipoDerivacion.FIRMA);
        firma.setEstadoDerivacion(EstadoDerivacion.PENDIENTE);
        when(repositorio.findById(1L)).thenReturn(Optional.of(firma));
        var visacion = new Derivacion();
        visacion.setTipo(TipoDerivacion.VISACION);
        visacion.setEstadoDerivacion(EstadoDerivacion.DERIVADA);
        when(repositorio.findById(2L)).thenReturn(Optional.of(visacion));

        assertThrows(DerivacionExceptions.class, () -> servicio.crearSiguienteDerivacion(1L, 200));
        assertThrows(DerivacionExceptions.class, () -> servicio.crearSiguienteDerivacion(2L, 200));
        verify(repositorio, never()).save(any(Derivacion.class));
    }
}
