package com.newsolicitudes.newsolicitudes.services.derivacion;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.newsolicitudes.newsolicitudes.dto.DepartamentoResponse;
import com.newsolicitudes.newsolicitudes.dto.NivelDepartamento;
import com.newsolicitudes.newsolicitudes.entities.CambioDestinoDerivacion;
import com.newsolicitudes.newsolicitudes.entities.Derivacion;
import com.newsolicitudes.newsolicitudes.entities.Derivacion.EstadoDerivacion;
import com.newsolicitudes.newsolicitudes.entities.EntradaDerivacion;
import com.newsolicitudes.newsolicitudes.entities.Solicitud.EstadoSolicitud;
import com.newsolicitudes.newsolicitudes.repositories.CambioDestinoDerivacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.DerivacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.DerivacionRepository.EstadoVigente;
import com.newsolicitudes.newsolicitudes.repositories.EntradaDerivacionRepository;
import com.newsolicitudes.newsolicitudes.services.apidepartamento.ApiDepartamentoService;
import com.newsolicitudes.newsolicitudes.utlils.FechaUtils;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@Service
public class CambioDestinoDerivacionService {
    public static final String PERMISO = "CAMBIAR DESTINO DERIVACION";

    public record Destino(Long id, String nombre) { }
    public record Cambio(Long anterior, Long nueva, String rutOperador, LocalDateTime fecha) { }
    public record Opciones(Long derivacionId, Long recepcionId, List<Destino> destinos, List<Cambio> cambios) {
        public Opciones {
            destinos = List.copyOf(destinos);
            cambios = List.copyOf(cambios);
        }
    }
    public record Peticion(@NotNull @Positive Long derivacionId, @NotNull @Positive Long destinoId,
            @Positive Long recepcionId) { }

    private final DerivacionRepository derivaciones;
    private final EntradaDerivacionRepository entradas;
    private final CambioDestinoDerivacionRepository cambios;
    private final ApiDepartamentoService departamentos;
    private final DerivacionService flujo;
    private final TransactionTemplate transaccion;

    public CambioDestinoDerivacionService(DerivacionRepository derivaciones, EntradaDerivacionRepository entradas,
            CambioDestinoDerivacionRepository cambios, ApiDepartamentoService departamentos,
            DerivacionService flujo, PlatformTransactionManager transacciones) {
        this.derivaciones = derivaciones;
        this.entradas = entradas;
        this.cambios = cambios;
        this.departamentos = departamentos;
        this.flujo = flujo;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    public Opciones opciones(Long solicitudId) {
        List<Cambio> historial = cambios.findByNuevaSolicitudIdOrderByFechaAscIdAsc(solicitudId).stream()
                .map(c -> new Cambio(c.getAnterior().getId(), c.getNueva().getId(), c.getRutOperador(), c.getFecha()))
                .toList();
        Derivacion actual = derivaciones.findFirstBySolicitudIdOrderByIdDesc(solicitudId).orElse(null);
        if (actual == null || !esPendiente(actual)) {
            return new Opciones(null, null, List.of(), historial);
        }
        List<Destino> destinos = superiores(actual.getIdDepto()).stream()
                .map(d -> new Destino(d.getId(), d.getNombre())).toList();
        Long recepcion = entradas.findByDerivacionId(actual.getId()).map(EntradaDerivacion::getId).orElse(null);
        return new Opciones(actual.getId(), recepcion, destinos, historial);
    }

    public void cambiar(Long solicitudId, Peticion peticion, String rutOperador) {
        EstadoVigente vigente = exigirVigente(solicitudId, peticion.derivacionId());
        DepartamentoResponse destino = superiores(vigente.getIdDepto()).stream()
                .filter(d -> d.getId().equals(peticion.destinoId())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                        "El destino debe ser un superior de la derivación vigente."));
        var tipo = flujo.determinaTipoDerivacionFinal(destino, FechaUtils.fechaActual());
        transaccion.executeWithoutResult(status -> {
            Derivacion anterior = derivaciones.bloquearPorId(peticion.derivacionId())
                    .filter(d -> d.getSolicitud().getId().equals(solicitudId) && esPendiente(d)
                            && Objects.equals(d.getIdDepto(), vigente.getIdDepto()))
                    .orElseThrow(CambioDestinoDerivacionService::estadoCambio);
            exigirVigente(solicitudId, anterior.getId());
            guardarCambio(anterior, destino.getId(), tipo, peticion.recepcionId(), rutOperador);
        });
    }

    private EstadoVigente exigirVigente(Long solicitudId, Long derivacionId) {
        return derivaciones.buscarEstadoVigente(solicitudId, PageRequest.of(0, 1)).stream().findFirst()
                .filter(d -> d.getId().equals(derivacionId)
                        && d.getEstadoDerivacion() == EstadoDerivacion.PENDIENTE
                        && d.getEstadoSolicitud() == EstadoSolicitud.PENDIENTE)
                .orElseThrow(CambioDestinoDerivacionService::estadoCambio);
    }

    private void guardarCambio(Derivacion anterior, Long destino, Derivacion.TipoDerivacion tipo,
            Long recepcionConfirmada, String rutOperador) {
        EntradaDerivacion entrada = entradas.findByDerivacionId(anterior.getId()).orElse(null);
        Long recepcionActual = entrada == null ? null : entrada.getId();
        if (!Objects.equals(recepcionConfirmada, recepcionActual)) {
            throw estadoCambio();
        }
        anterior.setEstadoDerivacion(EstadoDerivacion.ANULADA);
        Derivacion nueva = new Derivacion();
        nueva.setSolicitud(anterior.getSolicitud());
        nueva.setEstadoDerivacion(EstadoDerivacion.PENDIENTE);
        nueva.setFechaDerivacion(FechaUtils.fechaActual());
        nueva.setIdDepto(destino);
        nueva.setTipo(tipo);
        cambios.save(new CambioDestinoDerivacion(anterior, derivaciones.save(nueva), rutOperador, entrada));
        if (entrada != null) {
            anterior.setEntrada(null);
            entradas.delete(entrada);
        }
    }

    private List<DepartamentoResponse> superiores(Long idActual) {
        List<DepartamentoResponse> ruta = new ArrayList<>();
        var visitados = new HashSet<Long>();
        DepartamentoResponse actual = obtenerDepartamento(idActual);
        visitados.add(idActual);
        while (actual.getIdDeptoSuperior() != null
                && !NivelDepartamento.DIRECCION.name().equals(actual.getNivelDepartamento())
                && !esAutoridadSuperior(actual)) {
            Long idSuperior = actual.getIdDeptoSuperior();
            if (!visitados.add(idSuperior)) {
                throw jerarquiaNoDisponible();
            }
            actual = obtenerDepartamento(idSuperior);
            if (!esAutoridadSuperior(actual)) {
                ruta.add(actual);
            }
        }
        return ruta;
    }

    private static boolean esAutoridadSuperior(DepartamentoResponse departamento) {
        String nivel = departamento.getNivelDepartamento();
        return NivelDepartamento.ADMINISTRACION.name().equals(nivel)
                || NivelDepartamento.ALCALDIA.name().equals(nivel);
    }

    private DepartamentoResponse obtenerDepartamento(Long id) {
        DepartamentoResponse departamento = departamentos.obtenerDepartamento(id);
        if (departamento == null || !id.equals(departamento.getId())) {
            throw jerarquiaNoDisponible();
        }
        return departamento;
    }

    private static boolean esPendiente(Derivacion derivacion) {
        return derivacion.getEstadoDerivacion() == EstadoDerivacion.PENDIENTE
                && derivacion.getSolicitud().getEstado() == EstadoSolicitud.PENDIENTE;
    }

    private static ResponseStatusException estadoCambio() {
        return new ResponseStatusException(HttpStatus.CONFLICT,
                "Cambió el estado de la derivación o de su recepción. Vuelva a cargar la solicitud.");
    }

    private static ResponseStatusException jerarquiaNoDisponible() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "No se pudo verificar la cadena de departamentos superiores.");
    }
}
