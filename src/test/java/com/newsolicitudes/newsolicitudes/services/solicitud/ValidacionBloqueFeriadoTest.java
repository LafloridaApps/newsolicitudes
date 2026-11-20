package com.newsolicitudes.newsolicitudes.services.solicitud;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.newsolicitudes.newsolicitudes.dto.ApiFeriadosResponse;
import com.newsolicitudes.newsolicitudes.dto.ApiFeriadosResponse.DetalleFeriado;
import com.newsolicitudes.newsolicitudes.dto.FuncionarioResponseApi;
import com.newsolicitudes.newsolicitudes.dto.SolicitudRequest;
import com.newsolicitudes.newsolicitudes.exceptions.SolicitudException;
import com.newsolicitudes.newsolicitudes.services.calculodias.CalculadoraDiasService;

class ValidacionBloqueFeriadoTest {

    @ParameterizedTest
    @CsvSource({
            "PLANTA,                    false, 12,  3, false, true",
            "CONTRATA,                   true, 12,  3, false, true",
            "Contrato Suplencia,        false, 12,  3, false, true",
            "SUPLENTE,                  false, 12,  3, false, true",
            "HONORARIOS,                false, 12,  3, false, false",
            "HONORARIOS,                 true, 12,  3, false, false",
            "PLANTA,                    false, 13,  3, false, false",
            "PLANTA,                    false,  9,  3, false, false",
            "PLANTA,                    false,  2,  3, false, true",
            "PLANTA,                    false, 12,  3,  true, false",
            "PLANTA,                    false, 12, 10, false, false"
    })
    void aplicaReglaSegunContratoSaldoYBloque(String contrato, boolean modoCorrido, int saldo,
            int diasCorridos, boolean tieneBloque, boolean rechaza) {
        var inicio = LocalDate.of(2026, 1, 5);
        var solicitud = new SolicitudRequest();
        solicitud.setTipoSolicitud("FERIADO");
        solicitud.setFechaInicio(inicio);
        solicitud.setFechaFin(inicio.plusDays(diasCorridos - 1));
        solicitud.setDiasCorridos(modoCorrido);

        var funcionario = new FuncionarioResponseApi();
        funcionario.setTipoContrato(contrato);
        var feriados = new ApiFeriadosResponse();
        feriados.setDiasPendientes(saldo);
        if (tieneBloque) {
            var detalle = new DetalleFeriado();
            detalle.setFechaInicio(inicio.minusMonths(1));
            detalle.setFechaTermino(detalle.getFechaInicio().plusDays(9));
            feriados.setDetalle(List.of(detalle));
        }

        var validacion = new ValidacionBloqueFeriado((rut, ident) -> feriados, new CalculadoraDiasService(null));
        double diasSolicitados = diasCorridos == 10 ? 8 : 3;
        if (rechaza) {
            assertThrows(SolicitudException.class, () -> validacion.validar(solicitud, funcionario, diasSolicitados));
        } else {
            assertDoesNotThrow(() -> validacion.validar(solicitud, funcionario, diasSolicitados));
        }
    }
}
