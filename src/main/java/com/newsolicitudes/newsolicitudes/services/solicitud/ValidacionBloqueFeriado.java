package com.newsolicitudes.newsolicitudes.services.solicitud;

import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Service;

import com.newsolicitudes.newsolicitudes.dto.ApiFeriadosResponse.DetalleFeriado;
import com.newsolicitudes.newsolicitudes.dto.FuncionarioResponseApi;
import com.newsolicitudes.newsolicitudes.dto.SolicitudRequest;
import com.newsolicitudes.newsolicitudes.exceptions.SolicitudException;
import com.newsolicitudes.newsolicitudes.services.apiferiados.ApiFeriadoLegalService;
import com.newsolicitudes.newsolicitudes.services.calculodias.CalculadoraDiasService;

import jakarta.transaction.Transactional;

@Service
public class ValidacionBloqueFeriado {
    private static final int MINIMO_BLOQUE = 10;

    private final ApiFeriadoLegalService apiFeriados;
    private final CalculadoraDiasService calculadoraDias;

    public ValidacionBloqueFeriado(ApiFeriadoLegalService apiFeriados, CalculadoraDiasService calculadoraDias) {
        this.apiFeriados = apiFeriados;
        this.calculadoraDias = calculadoraDias;
    }

    @Transactional(Transactional.TxType.NOT_SUPPORTED)
    public void validar(SolicitudRequest solicitud, FuncionarioResponseApi funcionario, double diasSolicitados) {
        if (!"FERIADO".equalsIgnoreCase(solicitud.getTipoSolicitud()) || funcionario.isPermiteDiasCorridos()) {
            return;
        }
        long diasCorridos = calculadoraDias.contarDiasCorridos(solicitud.getFechaInicio(), solicitud.getFechaFin());
        var feriados = apiFeriados.obtenerFeriadosByRut(funcionario.getRut(), funcionario.getIdent());
        if (feriados == null) {
            throw new SolicitudException("No fue posible consultar el saldo de feriado legal. Intente nuevamente.");
        }

        int saldoPrevio = feriados.getDiasPendientes();
        double saldoRestante = saldoPrevio - diasSolicitados;
        if (saldoRestante < 0) {
            throw new SolicitudException("No tienes saldo suficiente.");
        }
        if (diasCorridos < MINIMO_BLOQUE && saldoPrevio >= MINIMO_BLOQUE && saldoRestante < MINIMO_BLOQUE
                && !tieneBloque(feriados.getDetalle())) {
            throw new SolicitudException("Debes conservar saldo para tomar un bloque de al menos 10 días corridos.");
        }
    }

    private boolean tieneBloque(List<DetalleFeriado> detalle) {
        return detalle != null && detalle.stream().anyMatch(this::esBloque);
    }

    private boolean esBloque(DetalleFeriado feriado) {
        if (feriado == null) {
            return false;
        }
        LocalDate inicio = feriado.getFechaInicio();
        LocalDate fin = feriado.getFechaTermino();
        return inicio != null && fin != null && !fin.isBefore(inicio)
                && calculadoraDias.contarDiasCorridos(inicio, fin) >= MINIMO_BLOQUE;
    }
}
