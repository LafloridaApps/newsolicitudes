package com.newsolicitudes.newsolicitudes.services.trazabilidad;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.joining;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;

import com.newsolicitudes.newsolicitudes.dto.FuncionarioResponseApi;
import com.newsolicitudes.newsolicitudes.dto.Trazabilidad;
import com.newsolicitudes.newsolicitudes.dto.Trazabilidad.Firma;
import com.newsolicitudes.newsolicitudes.dto.Trazabilidad.Recepcion;
import com.newsolicitudes.newsolicitudes.entities.Aprobacion;
import com.newsolicitudes.newsolicitudes.entities.Derivacion;
import com.newsolicitudes.newsolicitudes.entities.Derivacion.EstadoDerivacion;
import com.newsolicitudes.newsolicitudes.entities.Derivacion.TipoDerivacion;
import com.newsolicitudes.newsolicitudes.entities.Solicitud;
import com.newsolicitudes.newsolicitudes.entities.SolicitudAnulacion.EstadoSolicitudAnulacion;
import com.newsolicitudes.newsolicitudes.entities.Subrogancia;
import com.newsolicitudes.newsolicitudes.entities.enums.EstadoTrazabilidad;
import com.newsolicitudes.newsolicitudes.exceptions.NotFoundException;
import com.newsolicitudes.newsolicitudes.repositories.AnulacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.DerivacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.PostergacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.SolicitudAnulacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.SubroganciaRepository;
import com.newsolicitudes.newsolicitudes.services.departamento.DepartamentoService;
import com.newsolicitudes.newsolicitudes.services.funcionario.FuncionarioService;

@Service
public class TrazabilidadServiceImpl implements TrazabilidadService {

    private final PostergacionRepository postergacionRepository;
    private final FuncionarioService funcionarioService;
    private final DepartamentoService departamentoService;
    private final DerivacionRepository derivacionRepository;
    private final SubroganciaRepository subroganciaRepository;
    private final AnulacionRepository anulacionRepository;
    private final SolicitudAnulacionRepository solicitudAnulacionRepository;

    public TrazabilidadServiceImpl(PostergacionRepository postergacionRepository,
            FuncionarioService funcionarioService, DepartamentoService departamentoService,
            DerivacionRepository derivacionRepository,
            SubroganciaRepository subroganciaRepository, AnulacionRepository anulacionRepository,
            SolicitudAnulacionRepository solicitudAnulacionRepository) {
        this.postergacionRepository = postergacionRepository;
        this.funcionarioService = funcionarioService;
        this.departamentoService = departamentoService;
        this.derivacionRepository = derivacionRepository;
        this.subroganciaRepository = subroganciaRepository;
        this.anulacionRepository = anulacionRepository;
        this.solicitudAnulacionRepository = solicitudAnulacionRepository;
    }

    @Override
    public Map<Long, List<Trazabilidad>> construirTrazabilidad(List<Solicitud> solicitudes,
            Map<Long, Aprobacion> aprobaciones) {
        if (solicitudes.isEmpty()) {
            return Map.of();
        }
        var ids = solicitudes.stream().map(Solicitud::getId).toList();
        var eventos = new HashMap<Long, List<Trazabilidad>>();
        solicitudes.forEach(s -> eventos.put(s.getId(), new ArrayList<>()));
        var subrogancias = buscarSubrogancias(aprobaciones.values());
        var funcionarios = new HashMap<Integer, FuncionarioResponseApi>();
        var departamentos = new HashMap<Long, String>();
        var derivaciones = derivacionRepository.findBySolicitudIdInOrderByFechaDerivacionAscIdAsc(ids)
                .stream().collect(groupingBy(d -> d.getSolicitud().getId()));

        derivaciones.forEach((id, etapas) -> {
            Aprobacion aprobacion = aprobaciones.get(id);
            Derivacion etapaFirmada = aprobacion == null ? null : etapaFirmada(etapas);
            for (Derivacion etapa : etapas) {
                String departamento = departamento(etapa.getIdDepto(), departamentos);
                eventos.get(id).add(mapearDerivacion(etapa, etapa == etapaFirmada ? aprobacion : null,
                        subrogancias, departamento, funcionarios));
            }
        });
        agregarResoluciones(solicitudes, ids, eventos, funcionarios, departamentos);
        return eventos;
    }

    private Map<Integer, List<Subrogancia>> buscarSubrogancias(Collection<Aprobacion> aprobaciones) {
        var fechadas = aprobaciones.stream()
                .filter(a -> a.getFechaAprobacion() != null && a.getRut() != null)
                .toList();
        if (fechadas.isEmpty()) {
            return Map.of();
        }
        var fechas = fechadas.stream().map(Aprobacion::getFechaAprobacion).sorted().toList();
        var firmantes = fechadas.stream().map(Aprobacion::getRut).distinct().toList();
        return subroganciaRepository.findBySubroganteInAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(
                firmantes, fechas.getLast(), fechas.getFirst()).stream().collect(groupingBy(Subrogancia::getSubrogante));
    }

    private Derivacion etapaFirmada(List<Derivacion> etapas) {
        return etapas.reversed().stream()
                .filter(etapa -> etapa.getEstadoDerivacion() == EstadoDerivacion.FINALIZADA)
                .findFirst()
                .orElseGet(() -> etapas.reversed().stream()
                        .filter(etapa -> etapa.getTipo() == TipoDerivacion.FIRMA)
                        .findFirst()
                        .orElse(null));
    }

    private Trazabilidad mapearDerivacion(Derivacion derivacion, Aprobacion aprobacion,
            Map<Integer, List<Subrogancia>> subrogancias, String departamento, Map<Integer, FuncionarioResponseApi> funcionarios) {
        var entrada = derivacion.getEntrada();
        var recepcion = entrada == null ? new Recepcion(false, null, null)
                : new Recepcion(true, entrada.getFechaRecepcion(), nombre(entrada.getRut(), funcionarios));
        boolean requiereFirma = derivacion.getTipo() == TipoDerivacion.FIRMA;
        var firma = mapearFirma(derivacion, aprobacion, subrogancias, funcionarios);
        var estado = estadoDerivacion(derivacion, recepcion, firma);
        String usuario = firma == null ? recepcion.responsable() : firma.firmante();
        return new Trazabilidad(derivacion.getId(), fecha(derivacion.getFechaDerivacion()),
                requiereFirma ? "Aprobación" : "Visación", usuario == null ? "Pendiente" : usuario,
                departamento, estado, null, recepcion, firma);
    }

    private Firma mapearFirma(Derivacion derivacion, Aprobacion aprobacion,
            Map<Integer, List<Subrogancia>> subrogancias, Map<Integer, FuncionarioResponseApi> funcionarios) {
        if (aprobacion == null) {
            return null;
        }
        Integer firmante = aprobacion.getRut();
        LocalDate fecha = aprobacion.getFechaAprobacion();
        var candidatas = firmante == null ? List.<Subrogancia>of() : subrogancias.getOrDefault(firmante, List.of());
        var titulares = candidatas.stream()
                .filter(s -> Objects.equals(s.getIdDepto(), derivacion.getIdDepto()))
                .filter(s -> fecha != null && !fecha.isBefore(s.getFechaInicio()) && !fecha.isAfter(s.getFechaFin()))
                .map(Subrogancia::getJefeDepartamento)
                .filter(Objects::nonNull)
                .filter(titular -> !titular.equals(firmante))
                .distinct()
                .toList();
        String titular = titulares.size() == 1 ? nombre(titulares.getFirst(), funcionarios) : null;
        return new Firma(fecha, nombre(firmante, funcionarios), titular);
    }

    private EstadoTrazabilidad estadoDerivacion(Derivacion derivacion, Recepcion recepcion, Firma firma) {
        if (firma != null || derivacion.getEstadoDerivacion() == EstadoDerivacion.FINALIZADA
                || derivacion.getEstadoDerivacion() == EstadoDerivacion.DERIVADA) {
            return EstadoTrazabilidad.REALIZADO;
        }
        return recepcion.recepcionada() ? EstadoTrazabilidad.RECIBIDO : EstadoTrazabilidad.PENDIENTE;
    }

    private void agregarResoluciones(List<Solicitud> solicitudes, List<Long> ids,
            Map<Long, List<Trazabilidad>> eventos, Map<Integer, FuncionarioResponseApi> funcionarios,
            Map<Long, String> departamentos) {
        var postergadas = solicitudes.stream().filter(s -> s.getEstado() == Solicitud.EstadoSolicitud.POSTERGADA)
                .map(Solicitud::getId).toList();
        if (!postergadas.isEmpty()) {
            postergacionRepository.findBySolicitudIdInOrderByIdAsc(postergadas).forEach(p ->
                    eventos.get(p.getSolicitud().getId()).add(new Trazabilidad(null, fecha(p.getFechaPostergacion()),
                            "Postergación", nombre(p.getRutPostergacion(), funcionarios),
                            departamento(funcionario(p.getRutPostergacion(), funcionarios).getCodDepto(), departamentos),
                            EstadoTrazabilidad.POSTERGADA, p.getGlosa(), null, null)));
        }
        anulacionRepository.findBySolicitudIdIn(ids).forEach(a ->
                eventos.get(a.getSolicitud().getId()).add(new Trazabilidad(null, fecha(a.getFechaAnulacion()),
                        "Anulación", nombre(a.getRutAprobador(), funcionarios), null,
                        EstadoTrazabilidad.ANULADA, a.getSolicitudAnulacion().getMotivo(), null, null)));
        solicitudAnulacionRepository.findBySolicitudIdInAndEstado(ids, EstadoSolicitudAnulacion.PENDIENTE).forEach(a ->
                eventos.get(a.getSolicitud().getId()).add(new Trazabilidad(null, fecha(a.getFechaSolicitud()),
                        "Solicitud de anulación", nombre(a.getRutSolicitante(), funcionarios), null,
                        EstadoTrazabilidad.PENDIENTE, a.getMotivo(), null, null)));
    }

    private String nombre(Integer rut, Map<Integer, FuncionarioResponseApi> funcionarios) {
        var funcionario = funcionario(rut, funcionarios);
        String nombre = Stream.of(funcionario.getNombre(), funcionario.getApellidoPaterno(),
                funcionario.getApellidoMaterno()).filter(Objects::nonNull)
                .filter(parte -> !parte.isBlank()).collect(joining(" "));
        return nombre.isBlank() ? null : nombre;
    }

    private FuncionarioResponseApi funcionario(Integer rut, Map<Integer, FuncionarioResponseApi> funcionarios) {
        if (rut == null) {
            return new FuncionarioResponseApi();
        }
        return funcionarios.computeIfAbsent(rut, id -> {
            try {
                return Objects.requireNonNullElseGet(funcionarioService.getFuncionarioByRut(id),
                        FuncionarioResponseApi::new);
            } catch (NotFoundException e) {
                return new FuncionarioResponseApi();
            }
        });
    }

    private String departamento(Long id, Map<Long, String> departamentos) {
        return id == null ? null : departamentos.computeIfAbsent(id,
                depto -> departamentoService.getDepartamentoById(depto).getNombre());
    }

    private String fecha(LocalDate fecha) {
        return fecha == null ? null : fecha.toString();
    }
}
