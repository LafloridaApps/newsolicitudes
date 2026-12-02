package com.newsolicitudes.newsolicitudes.services.aprobacion;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.newsolicitudes.newsolicitudes.dto.AprobacionRequest;
import com.newsolicitudes.newsolicitudes.config.AppProperties;
import com.newsolicitudes.newsolicitudes.dto.DepartamentoResponse;
import com.newsolicitudes.newsolicitudes.dto.PdfDto;
import com.newsolicitudes.newsolicitudes.dto.NivelDepartamento;
import com.newsolicitudes.newsolicitudes.entities.Aprobacion;
import com.newsolicitudes.newsolicitudes.entities.Derivacion;
import com.newsolicitudes.newsolicitudes.entities.EntradaDerivacion;
import com.newsolicitudes.newsolicitudes.entities.Solicitud;
import com.newsolicitudes.newsolicitudes.entities.Subrogancia;
import com.newsolicitudes.newsolicitudes.entities.Derivacion.EstadoDerivacion;
import com.newsolicitudes.newsolicitudes.entities.Derivacion.TipoDerivacion;
import com.newsolicitudes.newsolicitudes.entities.Solicitud.EstadoSolicitud;
import com.newsolicitudes.newsolicitudes.exceptions.AprobacionException;
import com.newsolicitudes.newsolicitudes.repositories.AprobacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.DerivacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.SolicitudRepository;
import com.newsolicitudes.newsolicitudes.repositories.SubroganciaRepository;
import com.newsolicitudes.newsolicitudes.repositories.VisacionRepository;
import com.newsolicitudes.newsolicitudes.services.departamento.DepartamentoService;
import com.newsolicitudes.newsolicitudes.services.firma.FirmaService;
import com.newsolicitudes.newsolicitudes.services.funcionario.FuncionarioService;
import com.newsolicitudes.newsolicitudes.services.mapper.PdfDtoMapper;
import com.newsolicitudes.newsolicitudes.services.notificacion.NotificacionService;
import com.newsolicitudes.newsolicitudes.utlils.DepartamentoUtils;
import com.newsolicitudes.newsolicitudes.utlils.FechaUtils;
import com.newsolicitudes.newsolicitudes.utlils.RepositoryUtils;

@Service
public class AprobacionServiceImpl implements AprobacionService {

    private static final Logger logger = LoggerFactory.getLogger(AprobacionServiceImpl.class);

    private final AprobacionRepository aprobacionRepository;
    private final SolicitudRepository solicitudRepository;
    private final DerivacionRepository derivacionRepository;
    private final VisacionRepository visacionRepository;
    private final DepartamentoService departamentoService;
    private final SubroganciaRepository subroganciaRepository;
    private final PdfDtoMapper pdfDtoMapper;
    private final FirmaService firmaService;
    private final FuncionarioService funcionarioService;
    private final NotificacionService notificacionService;
    private final AppProperties appProperties;
    private static final String SUBJECT_MAIL = "Aprobación de Solicitud";
    private static final String TEMPLATE_MAIL = "aprobacion";
    private static final String ERROR_MESSAGE_FIRMA = "No se puede firmar la solicitud. Su firma podría no estar vigente o existe un error de conexión";

    public AprobacionServiceImpl(
            AprobacionRepository aprobacionRepository,
            SolicitudRepository solicitudRepository,
            DerivacionRepository derivacionRepository,
            VisacionRepository visacionRepository,
            DepartamentoService departamentoService,
            SubroganciaRepository subroganciaRepository,
            PdfDtoMapper pdfDtoMapper,
            FirmaService firmaService,
            FuncionarioService funcionarioService,
            NotificacionService notificacionService,
            AppProperties appProperties) {
        this.aprobacionRepository = aprobacionRepository;
        this.solicitudRepository = solicitudRepository;
        this.derivacionRepository = derivacionRepository;
        this.visacionRepository = visacionRepository;
        this.departamentoService = departamentoService;
        this.subroganciaRepository = subroganciaRepository;
        this.pdfDtoMapper = pdfDtoMapper;
        this.firmaService = firmaService;
        this.funcionarioService = funcionarioService;
        this.notificacionService = notificacionService;
        this.appProperties = appProperties;
    }

    @Override
    @Transactional
    public void aprobarSolicitud(AprobacionRequest request) {

        Derivacion derivacion = getDerivacionById(request.getIdDerivacion());
        if (derivacion.getEstadoDerivacion() == EstadoDerivacion.ANULADA) {
            throw new AprobacionException("La derivación ya no admite aprobación.");
        }
        Solicitud solicitud = derivacion.getSolicitud();
        logger.info("Solicitud recuperada: id={}, fechaInicio={}, fechaTermino={}",
            solicitud.getId(), solicitud.getFechaInicio(), solicitud.getFechaTermino());

        if (tieneAprobacion(solicitud)) {
            throw new AprobacionException(
                    "La solicitud " + solicitud.getId() + " ya ha sido aprobada.");
        }
        EntradaDerivacion entrada = derivacion.getEntrada();
        if (entrada == null || entrada.getRut() == null) {
            throw new AprobacionException(
                    "No se puede aprobar: la derivación no ha sido recepcionada por un funcionario.");
        }

        if (!shouldSkipVisacion(solicitud, request.getAprobadoPor(), derivacion) && !verificaVisacion(solicitud)) {
            throw new AprobacionException("El funcionario " + solicitud.getRut()
                    + " no tiene visación para la solicitud " + solicitud.getId());
        }

        derivacion.setEstadoDerivacion(EstadoDerivacion.FINALIZADA);
        derivacionRepository.save(derivacion);

        if (solicitud.getEstado() != EstadoSolicitud.POSTERGADA) {
            solicitud.setEstado(EstadoSolicitud.APROBADA);
        }
        solicitudRepository.save(solicitud);

        Aprobacion aprobacion = crearAprobacion(solicitud, request.getAprobadoPor());

        aprobacionRepository.save(aprobacion);

        String url = firmarPdf(solicitud);

        logger.debug(url);
        validarUrl(url);

        aprobacion.setUrlPdf(url);

        aprobacionRepository.save(aprobacion);

        if (validarCorreo(funcionarioService.getFuncionarioByRut(solicitud.getRut()).getEmail())) {
            sendMail(solicitud.getRut(), solicitud.getId());
        }

    }

    private boolean tieneAprobacion(Solicitud solicitud) {
        return aprobacionRepository.existsBySolicitud(solicitud);
    }

    private void validarUrl(String url) {
        if (url == null) {
            throw new AprobacionException(
                    ERROR_MESSAGE_FIRMA);
        }
        if (url.contains("ERROR")) {
            throw new AprobacionException(
                    ERROR_MESSAGE_FIRMA);
        }
    }

    private void sendMail(Integer rutSolicitante, Long idSolicitud) {

        String to = funcionarioService.getFuncionarioByRut(rutSolicitante).getEmail();
        String subject = SUBJECT_MAIL;
        String templateName = TEMPLATE_MAIL;
        Map<String, Object> body = new HashMap<>();
        body.put("link", appProperties.getLinkUrl());
        body.put("idSolicitud", idSolicitud);

        notificacionService.enviarNotificacion(to, subject, templateName, body);
    }

    private String firmarPdf(Solicitud solicitud) {

        PdfDto pdfDto = pdfDtoMapper.toPdfDto(solicitud);
        logger.info("Datos de PdfDto enviados a firmar: {}", pdfDto);
        return firmaService.firmarPdf(pdfDto);

    }

    private boolean validarCorreo(String email) {
        String emailRegex = "^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$";
        return email != null && email.matches(emailRegex);
    }

    private boolean shouldSkipVisacion(Solicitud solicitud, Integer approverRut, Derivacion derivacion) {
        if (derivacion.getTipo() == TipoDerivacion.FIRMA) {
            return true;
        }
        // Condition 1: Approver is a substitute director
        if (isSubrogandoComoDirector(approverRut)) {
            return true;
        }

        // Condition 2: Requester reports to a director
        DepartamentoResponse requesterDepto = departamentoService.getDepartamentoById(solicitud.getIdDepto());
        if (requesterDepto.getIdDeptoSuperior() != null) {
            DepartamentoResponse superiorDepto = departamentoService
                    .getDepartamentoById(requesterDepto.getIdDeptoSuperior());
            NivelDepartamento nivelSuperior = DepartamentoUtils.getNivelDepartamento(superiorDepto);
            if (DepartamentoUtils.tipoPorNivel(nivelSuperior) == TipoDerivacion.FIRMA) {
                return true;
            }
        }

        return false;
    }

    private boolean isSubrogandoComoDirector(Integer rutJefe) {
        List<Subrogancia> subrogancias = subroganciaRepository
                .findBySubroganteAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(rutJefe, FechaUtils.fechaActual(),
                        FechaUtils.fechaActual());
        if (subrogancias.isEmpty()) {
            return false;
        }

        for (Subrogancia subrogancia : subrogancias) {
            DepartamentoResponse deptoSubrogado = departamentoService.getDepartamentoById(subrogancia.getIdDepto());
            NivelDepartamento nivel = DepartamentoUtils.getNivelDepartamento(deptoSubrogado);
            if (DepartamentoUtils.tipoPorNivel(nivel) == TipoDerivacion.FIRMA) {
                return true;
            }
        }
        return false;
    }

    private boolean verificaVisacion(Solicitud solicitud) {
        return visacionRepository.existsBySolicitud(solicitud);
    }

    private Aprobacion crearAprobacion(Solicitud solicitud, Integer funcionario) {
        Aprobacion aprobacion = new Aprobacion();
        aprobacion.setFechaAprobacion(FechaUtils.fechaActual());
        aprobacion.setSolicitud(solicitud);
        aprobacion.setRut(funcionario);
        return aprobacion;
    }

    private Derivacion getDerivacionById(Long id) {
        return RepositoryUtils.findOrThrow(derivacionRepository.bloquearPorId(id),
                String.format("No existe la derivación %d", id));
    }

    @Override
    public void repairUrl(Long idSolicitud) {

        Solicitud solicitud = RepositoryUtils.findOrThrow(solicitudRepository.findById(idSolicitud),
                String.format("No existe la solicitud %d", idSolicitud));

        Aprobacion aprobacion = aprobacionRepository.findBySolicitud(solicitud)
                .orElseThrow(() -> new AprobacionException("No existe la aprobación para la solicitud " + idSolicitud));

        aprobacion.setUrlPdf(null);

        PdfDto pdfDto = pdfDtoMapper.toPdfDto(solicitud);
        logger.info("Datos de PdfDto enviados a firmar (reparación): {}", pdfDto);
        String nuevaUrl = firmaService.firmarPdf(pdfDto);

        validarUrl(nuevaUrl);

        aprobacion.setUrlPdf(nuevaUrl);

        aprobacionRepository.save(aprobacion);

    }

}