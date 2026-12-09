package com.newsolicitudes.newsolicitudes.services.ceropapel;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.newsolicitudes.newsolicitudes.entities.Subrogancia;
import com.newsolicitudes.newsolicitudes.repositories.SubroganciaRepository;

@Service
public class CancelacionCeroPapelService {
    private static final Logger LOG = LoggerFactory.getLogger(CancelacionCeroPapelService.class);
    private static final String PENDIENTE = "CANCELACION_PENDIENTE";

    public record Resultado(String message, Long id, Long tarea, boolean canceladaCeroPapel) {}

    private record Reserva(CeroPapelSubroganciaService.ProgramacionOriginal original, boolean soloConsultar,
            String estadoOriginal, String detalleOriginal) {}

    private final SubroganciaRepository subrogancias;
    private final CeroPapelSubroganciaService proveedor;
    private final TransactionTemplate transacciones;

    public CancelacionCeroPapelService(SubroganciaRepository subrogancias, CeroPapelSubroganciaService proveedor,
            PlatformTransactionManager gestor) {
        this.subrogancias = subrogancias;
        this.proveedor = proveedor;
        this.transacciones = new TransactionTemplate(gestor);
    }

    public Resultado eliminar(Long id) {
        String operacion = UUID.randomUUID().toString();
        Reserva reserva = transacciones.execute(tx -> reservarOEliminar(id, operacion));
        if (reserva == null) return new Resultado("Subrogancia eliminada de App Feriados.", id, null, false);

        try {
            proveedor.cancelarTarea(operacion, reserva.original(), reserva.soloConsultar());
        } catch (CeroPapelSubroganciaService.CancelacionRechazada rechazo) {
            if (!reserva.soloConsultar()) {
                try {
                    transacciones.executeWithoutResult(tx -> restaurar(id, reserva));
                } catch (RuntimeException fallo) {
                    throw sinConfirmar(id, operacion);
                }
            }
            throw new ResponseStatusException(HttpStatus.CONFLICT, rechazo.getMessage() + " Referencia " + operacion);
        } catch (RuntimeException fallo) {
            throw sinConfirmar(id, operacion);
        }

        try {
            transacciones.executeWithoutResult(tx -> eliminarConfirmada(id, reserva.original().tarea()));
        } catch (RuntimeException fallo) {
            LOG.warn("CeroPapel cancelación remota confirmada; borrado local pendiente subroganciaLocal={} tare_id={} operacionId={}",
                    id, reserva.original().tarea(), operacion);
            throw sinConfirmar(id, operacion);
        }
        LOG.info("CeroPapel cancelación guardada subroganciaLocal={} tare_id={} operacionId={}",
                id, reserva.original().tarea(), operacion);
        return new Resultado("Programación cancelada en Cero Papel y subrogancia eliminada de App Feriados.",
                id, reserva.original().tarea(), true);
    }

    private Reserva reservarOEliminar(Long id, String operacion) {
        var registro = subrogancias.findForUpdate(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe la subrogancia."));
        if (registro.getCeroPapelReprogramacionId() != null) {
            throw conflicto("La subrogancia tiene una reprogramación pendiente de conciliación.");
        }
        if (registro.getCeroPapelSubroganciaId() != null) {
            throw conflicto("La subrogancia tiene un registro de activación en Cero Papel. Contacte a soporte para revisar su estado.");
        }
        if (registro.getCeroPapelTareaId() == null) {
            eliminarSoloLocal(registro);
            return null;
        }
        if (registro.getCeroPapelPerfilId() == null || registro.getCeroPapelPerfilId() <= 0
                || registro.getCeroPapelTareaId() <= 0 || registro.getSubrogante() == null) {
            throw conflicto("Faltan datos para verificar la programación en Cero Papel.");
        }

        String estado = registro.getCeroPapelEstado();
        String detalle = registro.getCeroPapelDetalle();
        boolean soloConsultar = PENDIENTE.equals(estado);
        if (!soloConsultar) {
            registro.setCeroPapelEstado(PENDIENTE);
            registro.setCeroPapelDetalle("Cancelación pendiente de confirmación en Cero Papel. Referencia " + operacion);
        }
        var original = new CeroPapelSubroganciaService.ProgramacionOriginal(id, registro.getCeroPapelPerfilId(),
                registro.getCeroPapelTareaId(), registro.getSubrogante(), registro.getFechaInicio(), registro.getFechaFin());
        return new Reserva(original, soloConsultar, estado, detalle);
    }

    private void eliminarSoloLocal(Subrogancia registro) {
        String estado = java.util.Objects.requireNonNullElse(registro.getCeroPapelEstado(), "");
        boolean altaIncierta = switch (estado) {
            case "ENVIADA", "ENVIO_INCIERTO", "PENDIENTE_ENVIO", PENDIENTE -> true;
            case "ERROR" -> registro.getCeroPapelPerfilId() != null;
            default -> false;
        };
        if (altaIncierta) {
            throw conflicto("No se puede descartar que exista una subrogancia en Cero Papel. Solicite su verificación.");
        }
        subrogancias.delete(registro);
    }

    private void restaurar(Long id, Reserva reserva) {
        subrogancias.findForUpdate(id).filter(actual -> esReserva(actual, reserva.original().tarea()))
                .ifPresent(actual -> {
                    actual.setCeroPapelEstado(reserva.estadoOriginal());
                    actual.setCeroPapelDetalle(reserva.detalleOriginal());
                });
    }

    private void eliminarConfirmada(Long id, Long tarea) {
        subrogancias.findForUpdate(id).ifPresent(actual -> {
            if (!esReserva(actual, tarea)) throw conflicto("Cambió el registro durante la cancelación.");
            subrogancias.delete(actual);
        });
    }

    private boolean esReserva(Subrogancia actual, Long tarea) {
        return PENDIENTE.equals(actual.getCeroPapelEstado()) && tarea.equals(actual.getCeroPapelTareaId())
                && actual.getCeroPapelSubroganciaId() == null;
    }

    private ResponseStatusException sinConfirmar(Long id, String operacion) {
        LOG.warn("CeroPapel cancelación sin confirmación local subroganciaLocal={} operacionId={}", id, operacion);
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "La cancelación quedó pendiente de verificación. El registro no se borró. Referencia " + operacion);
    }

    private ResponseStatusException conflicto(String mensaje) {
        return new ResponseStatusException(HttpStatus.CONFLICT, mensaje);
    }
}
