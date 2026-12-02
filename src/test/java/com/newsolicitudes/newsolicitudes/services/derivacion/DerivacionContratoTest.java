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
import com.newsolicitudes.newsolicitudes.exceptions.SolicitudException;
import com.newsolicitudes.newsolicitudes.repositories.DerivacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.SubroganciaRepository;
import com.newsolicitudes.newsolicitudes.services.departamento.DepartamentoService;
import com.newsolicitudes.newsolicitudes.services.visacion.VisacionService;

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
        when(repositorio.bloquearPorId(1L)).thenReturn(Optional.of(firma));
        var visacion = new Derivacion();
        visacion.setTipo(TipoDerivacion.VISACION);
        visacion.setEstadoDerivacion(EstadoDerivacion.DERIVADA);
        when(repositorio.bloquearPorId(2L)).thenReturn(Optional.of(visacion));

        assertThrows(DerivacionExceptions.class, () -> servicio.crearSiguienteDerivacion(1L, 200));
        assertThrows(DerivacionExceptions.class, () -> servicio.crearSiguienteDerivacion(2L, 200));
        verify(repositorio, never()).save(any(Derivacion.class));
    }

    @Test
    void conservaVisacionPendienteCuandoNoHayJefaturaParaDerivar() {
        var repositorio = mock(DerivacionRepository.class);
        var departamentos = mock(DepartamentoService.class);
        var visaciones = mock(VisacionService.class);
        var servicio = new DerivacionServiceImpl(repositorio, null, null, null, departamentos,
                null, null, null, visaciones, null, null);
        var derivacion = new Derivacion();
        derivacion.setTipo(TipoDerivacion.VISACION);
        derivacion.setEstadoDerivacion(EstadoDerivacion.PENDIENTE);
        derivacion.setIdDepto(2L);
        var departamento = new DepartamentoResponse();
        departamento.setRutJefe(200);
        when(repositorio.bloquearPorId(1L)).thenReturn(Optional.of(derivacion));
        when(departamentos.getDepartamentoById(2L)).thenReturn(departamento);
        var sinJefatura = new SolicitudException("No se encontró una jefatura disponible.");
        when(departamentos.getDepartamentoDestino(eq(200), same(departamento),
                any(LocalDate.class), any(LocalDate.class))).thenThrow(sinJefatura);

        assertEquals(sinJefatura, assertThrows(SolicitudException.class,
                () -> servicio.crearSiguienteDerivacion(1L, 200)));
        assertEquals(EstadoDerivacion.PENDIENTE, derivacion.getEstadoDerivacion());
        verify(repositorio, never()).save(any(Derivacion.class));
        verifyNoInteractions(visaciones);
    }
}
