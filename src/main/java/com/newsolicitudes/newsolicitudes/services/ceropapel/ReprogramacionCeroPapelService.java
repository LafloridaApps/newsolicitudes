package com.newsolicitudes.newsolicitudes.services.ceropapel;

import java.time.LocalDate;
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
import com.newsolicitudes.newsolicitudes.utlils.FechaUtils;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@Service
public class ReprogramacionCeroPapelService {
    public record Solicitud(@NotNull @Positive Integer rutSubrogante,
            @NotNull LocalDate fechaInicio, @NotNull LocalDate fechaFin) {}

    public record Resultado(String operacionId, Long id, Long tareaAnterior, Long tarea,
            Long subroganciaRemota, boolean inmediata) {}

    private static final Logger LOG = LoggerFactory.getLogger(ReprogramacionCeroPapelService.class);
    private final SubroganciaRepository repository;
    private final CeroPapelSubroganciaService proveedor;
    private final TransactionTemplate transacciones;

    public ReprogramacionCeroPapelService(SubroganciaRepository repository, CeroPapelSubroganciaService proveedor,
            PlatformTransactionManager gestor) {
        this.repository = repository;
        this.proveedor = proveedor;
        this.transacciones = new TransactionTemplate(gestor);
    }

    public Resultado reprogramar(Long id, Solicitud cambio) {
        String operacion = UUID.randomUUID().toString();
        var original = transacciones.execute(estado -> reservar(id, cambio, operacion));
        LOG.info("CeroPapel reprogramacion reservada operacionId={} subroganciaLocal={} tare_id_anterior={}",
                operacion, id, original.tarea());
        try {
            var reemplazo = proveedor.reprogramar(operacion, original, cambio);
            transacciones.executeWithoutResult(estado -> aplicar(id, cambio, operacion, reemplazo));
            LOG.info("CeroPapel reprogramacion guardada operacionId={} subroganciaLocal={} tare_id_anterior={} tare_id={}",
                    operacion, id, original.tarea(), reemplazo.tarea());
            return new Resultado(operacion, id, original.tarea(), reemplazo.tarea(),
                    reemplazo.subrogancia(), reemplazo.inmediata());
        } catch (CeroPapelSubroganciaService.ReprogramacionRechazada rechazo) {
            transacciones.executeWithoutResult(estado -> reservada(id, operacion).limpiarReprogramacion());
            LOG.warn("CeroPapel reprogramacion rechazada operacionId={} subroganciaLocal={} resultado=ORIGINAL_CONSERVADA",
                    operacion, id);
            throw new ResponseStatusException(HttpStatus.CONFLICT, rechazo.getMessage() + " Operación " + operacion);
        } catch (RuntimeException error) {
            LOG.warn("CeroPapel reprogramacion requiere conciliacion operacionId={} subroganciaLocal={} tare_id_anterior={} tipo={}",
                    operacion, id, original.tarea(), error.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "El resultado requiere conciliación antes de otro cambio. Operación " + operacion);
        }
    }

    private CeroPapelSubroganciaService.ProgramacionOriginal reservar(Long id, Solicitud cambio, String operacion) {
        Subrogancia actual = bloquear(id);
        validar(actual, cambio);
        actual.registrarReprogramacion(operacion, cambio.rutSubrogante(), cambio.fechaInicio(), cambio.fechaFin());
        return new CeroPapelSubroganciaService.ProgramacionOriginal(id, actual.getCeroPapelPerfilId(),
                actual.getCeroPapelTareaId(), actual.getSubrogante(), actual.getFechaInicio(), actual.getFechaFin());
    }

    private void validar(Subrogancia actual, Solicitud cambio) {
        if (actual.getCeroPapelReprogramacionId() != null) {
            throw conflicto("Existe una operación pendiente de conciliación. Operación "
                    + actual.getCeroPapelReprogramacionId());
        }
        if (actual.getSolicitudId() != null || !"ENVIADA".equals(actual.getCeroPapelEstado())
                || actual.getCeroPapelPerfilId() == null || actual.getCeroPapelTareaId() == null
                || actual.getCeroPapelSubroganciaId() != null) {
            throw conflicto("Solo se puede reprogramar un alta manual pendiente confirmada en Cero Papel.");
        }
        var ahora = FechaUtils.getCurrentDateTime();
        if (cambio.fechaInicio().isBefore(ahora.toLocalDate())
                || cambio.fechaFin().isBefore(cambio.fechaInicio())
                || !cambio.fechaFin().atTime(23, 59, 59).isAfter(ahora)
                || cambio.rutSubrogante().equals(actual.getJefeDepartamento())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Período o subrogante inválido.");
        }
        if (repository.existsByIdNotAndJefeDepartamentoAndIdDeptoAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(
                actual.getId(), actual.getJefeDepartamento(), actual.getIdDepto(), cambio.fechaFin(), cambio.fechaInicio())) {
            throw conflicto("El período coincide con otra subrogancia local del cargo.");
        }
    }

    private void aplicar(Long id, Solicitud cambio, String operacion,
            CeroPapelSubroganciaService.ReemplazoConfirmado reemplazo) {
        Subrogancia actual = reservada(id, operacion);
        actual.setSubrogante(cambio.rutSubrogante());
        actual.setFechaInicio(cambio.fechaInicio());
        actual.setFechaFin(cambio.fechaFin());
        actual.setCeroPapelTareaId(reemplazo.tarea());
        actual.setCeroPapelSubroganciaId(reemplazo.subrogancia());
        actual.setCeroPapelDetalle(reemplazo.inmediata() ? "Subrogancia iniciada con término automático en Cero Papel"
                : "Subrogancia reprogramada en Cero Papel");
        actual.limpiarReprogramacion();
    }

    private Subrogancia reservada(Long id, String operacion) {
        Subrogancia actual = bloquear(id);
        if (!operacion.equals(actual.getCeroPapelReprogramacionId())) {
            throw conflicto("Cambió la operación pendiente.");
        }
        return actual;
    }

    private Subrogancia bloquear(Long id) {
        return repository.findForUpdate(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe la subrogancia."));
    }

    private ResponseStatusException conflicto(String mensaje) {
        return new ResponseStatusException(HttpStatus.CONFLICT, mensaje);
    }
}
