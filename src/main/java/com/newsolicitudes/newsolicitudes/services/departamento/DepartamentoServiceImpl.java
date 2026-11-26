package com.newsolicitudes.newsolicitudes.services.departamento;

import com.newsolicitudes.newsolicitudes.dto.BuzonDepartamento;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.newsolicitudes.newsolicitudes.dto.DepartamentoList;
import com.newsolicitudes.newsolicitudes.dto.DepartamentoResponse;
import com.newsolicitudes.newsolicitudes.dto.FuncionarioResponseApi;
import com.newsolicitudes.newsolicitudes.dto.RecordDepartamentoRequest;
import com.newsolicitudes.newsolicitudes.entities.Solicitud;
import com.newsolicitudes.newsolicitudes.entities.Subrogancia;
import com.newsolicitudes.newsolicitudes.exceptions.SolicitudException;
import com.newsolicitudes.newsolicitudes.repositories.SolicitudRepository;
import com.newsolicitudes.newsolicitudes.repositories.SubroganciaRepository;
import com.newsolicitudes.newsolicitudes.services.apiausencias.ApiAusenciasService;
import com.newsolicitudes.newsolicitudes.services.apidepartamento.ApiDepartamentoService;
import com.newsolicitudes.newsolicitudes.services.funcionario.FuncionarioService;
import com.newsolicitudes.newsolicitudes.utlils.FechaUtils;

@Service
public class DepartamentoServiceImpl implements DepartamentoService {

    private static final Logger logger = LoggerFactory.getLogger(DepartamentoServiceImpl.class);

    private final ApiDepartamentoService apiDepartamentoService;

    private final ApiAusenciasService apiAusenciasService;

    private final FuncionarioService funcionarioService;

    private final SolicitudRepository solicitudRepository;

    private final SubroganciaRepository subroganciaRepository;

    public DepartamentoServiceImpl(ApiDepartamentoService apiDepartamentoService,
            ApiAusenciasService apiAusenciasService, FuncionarioService funcionarioService,
            SolicitudRepository solicitudRepository, SubroganciaRepository subroganciaRepository) {
        this.apiDepartamentoService = apiDepartamentoService;
        this.apiAusenciasService = apiAusenciasService;
        this.funcionarioService = funcionarioService;
        this.solicitudRepository = solicitudRepository;
        this.subroganciaRepository = subroganciaRepository;
    }

    @Override
    public DepartamentoResponse getDepartamentoDestino(Integer rutSolicitante, DepartamentoResponse departamentoInicial,
            LocalDate fechaInicio, LocalDate fechaFin) {

        DepartamentoResponse dptoActual = departamentoInicial;

        if (rutSolicitante != null && rutSolicitante > 0) {
            LocalDate hoy = FechaUtils.fechaActual();
            List<Subrogancia> subroganciasActivas = subroganciaRepository
                    .findBySubroganteAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(rutSolicitante, hoy, hoy);

            if (!subroganciasActivas.isEmpty()) {
                DepartamentoResponse deptoSubrogado = getDepartamentoById(subroganciasActivas.get(0).getIdDepto());
                if (deptoSubrogado != null) {
                    dptoActual = getSuperior(deptoSubrogado);
                }
            }
        }

        Set<Long> departamentosVisitados = new HashSet<>();
        while (dptoActual != null && departamentosVisitados.add(dptoActual.getId())) {
            DepartamentoResponse resultado = procesarDepartamento(dptoActual, rutSolicitante, fechaInicio, fechaFin);
            if (resultado != null) {
                return resultado;
            }
            // Si no hay jefe en el depto actual, pasar al siguiente nivel.
            dptoActual = getSuperior(dptoActual);
        }

        throw new SolicitudException("No se encontró una jefatura disponible en la jerarquía para derivar la solicitud.");
    }

    private DepartamentoResponse procesarDepartamento(DepartamentoResponse dptoActual, Integer rutSolicitante,
            LocalDate fechaInicio, LocalDate fechaFin) {
        Integer rutJefe = dptoActual.getRutJefe();
        if (rutJefe == null || rutJefe <= 0 || rutJefe.equals(rutSolicitante)) {
            return null;
        }

        boolean jefeAusente = isAusenteEnFecha(rutJefe, fechaInicio)
                || hasAprobacion(rutJefe, fechaInicio, fechaFin);

        if (!jefeAusente) {
            // El jefe está disponible, este es el departamento de destino.
            logger.info("Jefe de departamento {} disponible. Retornando departamento.", dptoActual.getNombre());
            return dptoActual;
        }

        // Si el jefe está ausente, buscar subrogancia.
        Optional<Subrogancia> subroganciaActiva = findActiveSubrogate(rutJefe, fechaInicio, fechaFin);

        if (subroganciaActiva.isPresent()) {
            Integer rutSubrogante = subroganciaActiva.get().getSubrogante();

            if (!rutSubrogante.equals(rutSolicitante)) {
                logger.info(
                        "Jefe de {} ausente. Existe subrogante (RUT: {}). Retornando departamento para atención por subrogancia.",
                        dptoActual.getNombre(), rutSubrogante);
                return dptoActual;
            } else {
                logger.info("El subrogante es el mismo solicitante. Buscando en jerarquía superior.");
            }
        } else {
            // Si el jefe está ausente y no hay subrogante, continuar al superior.
            logger.info("Jefe de departamento {} no disponible y sin subrogancia. Buscando en jerarquía superior.",
                    dptoActual.getNombre());
        }
        return null;
    }

    private DepartamentoResponse getSuperior(DepartamentoResponse d) {
        DepartamentoResponse superior = null;
        if (d.getIdDeptoSuperior() != null) {
            superior = apiDepartamentoService.obtenerDepartamento(d.getIdDeptoSuperior());
        }
        return superior;
    }

    private Optional<Subrogancia> findActiveSubrogate(Integer rutJefe, LocalDate fechaInicio, LocalDate fechaFin) {
        List<Subrogancia> subrogancias = subroganciaRepository
                .findByJefeDepartamentoAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(rutJefe, fechaInicio,
                        fechaFin);
        return subrogancias.stream().findFirst();
    }

    @Override
    public DepartamentoResponse getDepartamentoById(Long id) {
        return apiDepartamentoService.obtenerDepartamento(id);
    }

    private boolean isAusenteEnFecha(Integer rut, LocalDate fecha) {

        FuncionarioResponseApi funcionario = funcionarioService.getFuncionarioByRut(rut);
        if (funcionario == null) {
            return true;
        }

        return !apiAusenciasService.getAusenciasByRutAndFechas(funcionario.getRut(),
                funcionario.getIdent(), fecha, fecha).isEmpty();

    }

    private boolean hasAprobacion(Integer rut, LocalDate fechaInicio, LocalDate fechaFin) {

        Optional<List<Solicitud>> optSolicitud = solicitudRepository.findByRutAndFechaInicioBetween(rut, fechaInicio,
                fechaFin);

        boolean hasAprob = false;
        if (optSolicitud.isPresent() && !optSolicitud.get().isEmpty()) {
            hasAprob = optSolicitud.get().stream()
                    .anyMatch(solicitud -> solicitud.getEstado() == Solicitud.EstadoSolicitud.APROBADA &&
                            !solicitud.getFechaInicio().isAfter(fechaFin) &&
                            !solicitud.getFechaTermino().isBefore(fechaInicio));
        }
        logger.debug("Funcionario con rut {} tiene aprobaciones entre {} y {}: {}", rut, fechaInicio, fechaFin,
                hasAprob);
        return hasAprob;
    }

    @Override
    public List<DepartamentoList> getDepartamentos() {
        return apiDepartamentoService.getDepartamentosList();
    }

    @Override
    public List<BuzonDepartamento> buscarJefaturas(Integer rut) {
        return apiDepartamentoService.buscarJefaturas(rut);
    }

    @Override
    public void updateJefeDepartamento(Long idDepto, Integer rutJefe) {
        apiDepartamentoService.updateJefeDepartamento(idDepto, rutJefe);
    }

    @Override
    public void updateNombreDepartamento(Long idDepto, String nombre) {
        apiDepartamentoService.updateNombreDepartamento(idDepto, nombre);
    }

    @Override
    public void updateCodigoExterno(Long idDepto, String codigoExterno) {
        apiDepartamentoService.updateCodigoExternoDepartamento(idDepto, codigoExterno);
    }

    @Override
    public void delteCodigoExternoByIdDepto(Long idDepto) {

        apiDepartamentoService.delteCodigoExternoByIdDepto(idDepto);

    }

    @Override
    public void agregarDepartamento(RecordDepartamentoRequest request) {
        apiDepartamentoService.agregarDepartamento(request);
    }

}
