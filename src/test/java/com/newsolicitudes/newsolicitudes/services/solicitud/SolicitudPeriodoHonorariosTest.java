package com.newsolicitudes.newsolicitudes.services.solicitud;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.YearMonth;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.newsolicitudes.newsolicitudes.dto.ConfiguracionDepartamento;
import com.newsolicitudes.newsolicitudes.dto.FuncionarioResponseApi;
import com.newsolicitudes.newsolicitudes.dto.SolicitudRequest;
import com.newsolicitudes.newsolicitudes.exceptions.SolicitudException;
import com.newsolicitudes.newsolicitudes.services.departamento.DepartamentoService;
import com.newsolicitudes.newsolicitudes.services.funcionario.FuncionarioService;
import com.newsolicitudes.newsolicitudes.utlils.FechaUtils;

class SolicitudPeriodoHonorariosTest {
    @ParameterizedTest
    @CsvSource({
            "11, -1, -1, false",
            "11, -1, 0, false",
            "18, 0, 1, true",
            "20, 1, 1, true",
            "20, 1, 2, true",
            "20, 0, 0, true",
            "1, -1, 0, true"
    })
    void compruebaAmbosExtremosDelRangoSegunElRegimen(
            int regimen, int desplazamientoInicio, int desplazamientoFin, boolean permiteContinuar) {
        var funcionarios = mock(FuncionarioService.class);
        var departamentos = mock(DepartamentoService.class);
        var funcionario = new FuncionarioResponseApi();
        funcionario.setIdent(regimen);
        funcionario.setCodDepto(7L);
        funcionario.setConfiguracionDepartamento(new ConfiguracionDepartamento("VALIDADO", "17100801", "Oficina"));
        when(funcionarios.getFuncionarioByRut(123)).thenReturn(funcionario);
        when(departamentos.getDepartamentoById(7L)).thenThrow(new SolicitudException("Departamento consultado"));
        var service = new SolicitudServiceImpl(null, null, null, departamentos, funcionarios,
                null, null, null, null, null, null, null, null, null);

        YearMonth mesActual = YearMonth.from(FechaUtils.fechaActual());
        var request = new SolicitudRequest();
        request.setRut(123);
        request.setFechaInicio(mesActual.plusMonths(desplazamientoInicio).atDay(1));
        request.setFechaFin(mesActual.plusMonths(desplazamientoFin).atEndOfMonth());

        var error = assertThrows(SolicitudException.class, () -> service.createSolicitud(request));
        if (permiteContinuar) {
            assertTrue(error.getMessage().contains("Departamento consultado"));
            verify(departamentos).getDepartamentoById(7L);
        } else {
            assertTrue(error.getMessage().contains("anteriores al mes en curso"));
            verifyNoInteractions(departamentos);
        }
    }
}
