package com.newsolicitudes.newsolicitudes.services.decretos;

import com.newsolicitudes.newsolicitudes.dto.DecretoConSolicitudesDTO;
import com.newsolicitudes.newsolicitudes.dto.SolicitudInfoDTO;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.newsolicitudes.newsolicitudes.services.apifuncionario.ApiExtFuncionarioService;

import com.newsolicitudes.newsolicitudes.dto.AprobacionList;
import com.newsolicitudes.newsolicitudes.dto.DecretoDeleteRequest;
import com.newsolicitudes.newsolicitudes.dto.DecretoDto;
import com.newsolicitudes.newsolicitudes.dto.FuncionarioResponseApi;
import com.newsolicitudes.newsolicitudes.entities.Decreto;
import com.newsolicitudes.newsolicitudes.entities.DecretoSolicitud;
import com.newsolicitudes.newsolicitudes.entities.Solicitud;
import com.newsolicitudes.newsolicitudes.repositories.DecretoRepository;
import com.newsolicitudes.newsolicitudes.repositories.DecretoSolicitudRepository;
import com.newsolicitudes.newsolicitudes.repositories.SolicitudRepository;
import com.newsolicitudes.newsolicitudes.services.funcionario.FuncionarioService;
import com.newsolicitudes.newsolicitudes.services.storage.AlmacenamientoDocumentos;
import com.newsolicitudes.newsolicitudes.utlils.FechaUtils;

import com.newsolicitudes.newsolicitudes.entities.Solicitud.EstadoSolicitud;
import com.newsolicitudes.newsolicitudes.exceptions.NotFoundException;

import java.util.Collections;
import java.util.Comparator;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

@Service
public class DecretoServiceImpl implements DecretoService {

    private static final Logger logger = LoggerFactory.getLogger(DecretoServiceImpl.class);
    private static final String DECRETO_NOT_FOUND = "Decreto no encontrado con id: ";

    private final SolicitudRepository solicitudRepository;
    private final DecretoRepository decretoRepository;
    private final DecretoSolicitudRepository decretoSolicitudRepository;
    private final FuncionarioService funcionarioService;
    private final AprobacionesDecretadasMapper mapper;
    private final DocumentoDecretoService documentoDecretoService;
    private final DocumentoExcelService documentoExcelService;
    private final AlmacenamientoDocumentos almacenamiento;
    private final ApiExtFuncionarioService apiExtFuncionarioService;
    private final com.newsolicitudes.newsolicitudes.repositories.AprobacionRepository aprobacionRepository;

    public DecretoServiceImpl(SolicitudRepository solicitudRepository, DecretoRepository decretoRepository,
            DecretoSolicitudRepository decretoSolicitudRepository, FuncionarioService funcionarioService,
            AprobacionesDecretadasMapper mapper, DocumentoDecretoService documentoDecretoService,
            DocumentoExcelService documentoExcelService, AlmacenamientoDocumentos almacenamiento,
            ApiExtFuncionarioService apiExtFuncionarioService,
            com.newsolicitudes.newsolicitudes.repositories.AprobacionRepository aprobacionRepository) {
        this.solicitudRepository = solicitudRepository;
        this.decretoRepository = decretoRepository;
        this.decretoSolicitudRepository = decretoSolicitudRepository;
        this.funcionarioService = funcionarioService;
        this.mapper = mapper;
        this.documentoDecretoService = documentoDecretoService;
        this.documentoExcelService = documentoExcelService;
        this.almacenamiento = almacenamiento;
        this.apiExtFuncionarioService = apiExtFuncionarioService;
        this.aprobacionRepository = aprobacionRepository;
    }

    @Override
    @Transactional
    public List<AprobacionList> decretar(Set<Long> ids, Integer rut, String template) {
        logger.info("[decretar] Iniciando con {} ids, rut={}, template={}", ids.size(), rut, template);

        List<Solicitud> solicitudes = solicitudRepository.findAllById(ids);
        logger.info("[decretar] {} solicitudes encontradas en BD", solicitudes.size());

        if (solicitudes.size() != ids.size()) {
            logger.warn("[decretar] Se solicitaron {} ids pero solo se encontraron {} en BD", ids.size(), solicitudes.size());
        }

        List<AprobacionList> decretadas = new ArrayList<>();

        Decreto nuevoDecreto = new Decreto();
        nuevoDecreto.setRealizadoPor(rut);
        nuevoDecreto.setFechaDecreto(FechaUtils.fechaActual());
        nuevoDecreto.setFechaHoraTransaccion(FechaUtils.getCurrentDateTime());

        Decreto decretoGuardado = decretoRepository.save(nuevoDecreto);
        logger.info("[decretar] Decreto guardado con id: {}", decretoGuardado.getId());

        for (Solicitud solicitud : solicitudes) {
            solicitud.setEstado(Solicitud.EstadoSolicitud.DECRETADA);

            DecretoSolicitud decretoSolicitud = new DecretoSolicitud(decretoGuardado, solicitud);
            decretoSolicitudRepository.save(decretoSolicitud);

            FuncionarioResponseApi funcionario = funcionarioService.getFuncionarioByRut(solicitud.getRut());
            logger.info("[decretar] Funcionario obtenido para solicitud {}: rut={}", solicitud.getId(), solicitud.getRut());

            AprobacionList dto = mapper.maptoAprobacionList(solicitud, funcionario, nuevoDecreto.getId());
            decretadas.add(dto);
        }

        List<AprobacionList> listaOrdenada = ordenarAprobaciones(decretadas);

        logger.info("[decretar] Generando documento Word con template: {}", template);
        String documentoPath = documentoDecretoService.generarDocumento(listaOrdenada, template);
        logger.info("[decretar] Documento Word generado en: {}", documentoPath);

        logger.info("[decretar] Generando Excel");
        documentoExcelService.generarExcel(listaOrdenada);
        logger.info("[decretar] Excel generado");

        nuevoDecreto.setDocumentoPath(documentoPath);
        decretoRepository.save(nuevoDecreto);
        logger.info("[decretar] documentoPath actualizado en decreto {}", nuevoDecreto.getId());

        solicitudRepository.saveAll(solicitudes);
        logger.info("[decretar] {} solicitudes actualizadas a estado DECRETADA", solicitudes.size());

        logger.info("[decretar] Finalizado OK, {} aprobaciones decretadas", listaOrdenada.size());
        return listaOrdenada;
    }

    private List<AprobacionList> ordenarAprobaciones(List<AprobacionList> aprobaciones) {
        return aprobaciones.stream()
                .sorted(Comparator.comparing(AprobacionList::getNombres, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(AprobacionList::getFechaSolicitud, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Override
    @Transactional
    public void revertirDecreto(DecretoDeleteRequest request) {
        if (request == null || request.getIds() == null || request.getIds().isEmpty()) {
            throw new IllegalArgumentException("La solicitud de eliminación de decretos no puede ser nula o vacía.");
        }

        for (Long decretoId : request.getIds()) {
            Decreto decreto = decretoRepository.findById(decretoId)
                    .orElseThrow(() -> new NotFoundException(DECRETO_NOT_FOUND + decretoId));

            // Revertir solicitudes asociadas
            List<Solicitud> solicitudesARevertir = new ArrayList<>();
            for (DecretoSolicitud ds : decreto.getDecretoSolicitudes()) {
                Solicitud solicitud = ds.getSolicitud();
                solicitud.setEstado(EstadoSolicitud.APROBADA);
                solicitudesARevertir.add(solicitud);
            }
            solicitudRepository.saveAll(solicitudesARevertir);

            decretoSolicitudRepository.deleteAll(decreto.getDecretoSolicitudes());

            decretoRepository.delete(decreto);
        }
    }

    @Override
    public List<DecretoDto> findDecretosByFecha(LocalDate fechaInicio, LocalDate fechaFin) {
        List<Decreto> decretos = decretoRepository.findAllByFechaDecretoBetween(fechaInicio, fechaFin);
        return decretos.stream()
                .map(decreto -> new DecretoDto(decreto.getId(), decreto.getFechaDecreto()))
                .toList();
    }

    @Override
    public byte[] getDecretoDocumento(Long id) {
        Decreto decreto = decretoRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(DECRETO_NOT_FOUND + id));
        String path = decreto.getDocumentoPath();
        if (path == null || path.isBlank()) {
            throw new NotFoundException("No se encuentra el documento para el decreto: " + id);
        }
        try {
            return almacenamiento.leerBytes(java.nio.file.Path.of(path));
        } catch (java.io.IOException e) {
            logger.error("Error al leer el archivo del decreto {} desde {}: {}", id, path, e.getMessage());
            throw new NotFoundException("No se encuentra el documento para el decreto: " + id);
        }
    }

    @Override
    public String getDecretoDocumentoPath(Long id) {
        Decreto decreto = decretoRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(DECRETO_NOT_FOUND + id));
        return decreto.getDocumentoPath();
    }

    @Override
    public byte[] getDecretoExcelDocumento(Long id) {
        Decreto decreto = decretoRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(DECRETO_NOT_FOUND + id));
        String path = decreto.getDocumentoPath();
        if (path == null || path.isBlank()) {
            throw new NotFoundException("No se encuentra el documento para el decreto: " + id);
        }
        String excelPath = path.replace("solicitudes.docx", "solicitudes.xlsx");
        try {
            return almacenamiento.leerBytes(java.nio.file.Path.of(excelPath));
        } catch (java.io.IOException e) {
            logger.error("Error al leer el Excel del decreto {} desde {}: {}", id, excelPath, e.getMessage());
            throw new NotFoundException("No se encuentra el Excel para el decreto: " + id);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Page<DecretoConSolicitudesDTO> searchDecretos(Long id, LocalDate fechaDesde, LocalDate fechaHasta,
            Integer rut, Long idSolicitud, String nombreFuncionario, Pageable pageable) {
        Specification<Decreto> spec = buildDecretoSpecification(id, fechaDesde, fechaHasta, rut, idSolicitud,
                nombreFuncionario);
        List<Decreto> decretos = decretoRepository.findAll(spec.and((root, query, criteriaBuilder) -> {
            query.distinct(true);
            return criteriaBuilder.conjunction();
        }));

        List<DecretoConSolicitudesDTO> dtos = decretos.stream()
                .map(decreto -> mapDecretoToDto(decreto, rut, idSolicitud))
                .collect(Collectors.toList());

        // Sort by apellidoPaterno
        Collections.sort(dtos, Comparator.comparing(dto -> {
            if (dto.getSolicitudes() == null || dto.getSolicitudes().isEmpty()) {
                return "";
            }
            String nombreCompleto = dto.getSolicitudes().get(0).getNombreFuncionario();
            if (nombreCompleto == null || nombreCompleto.equals("No disponible")) {
                return "";
            }
            String[] parts = nombreCompleto.split(" ");
            return parts.length > 1 ? parts[1] : "";
        }));

        int start = (int) pageable.getOffset();
        int end = Math.min((start + pageable.getPageSize()), dtos.size());
        return new PageImpl<>(dtos.subList(start, end), pageable, dtos.size());
    }

    private Specification<Decreto> buildDecretoSpecification(Long id, LocalDate fechaDesde, LocalDate fechaHasta,
            Integer rut, Long idSolicitud, String nombreFuncionario) {
        Specification<Decreto> spec = DecretoSpecification.withDecretoId(id)
                .and(DecretoSpecification.withFechaDecretoBetween(fechaDesde, fechaHasta))
                .and(DecretoSpecification.withRutFuncionario(rut))
                .and(DecretoSpecification.withSolicitudId(idSolicitud));

        if (nombreFuncionario != null && !nombreFuncionario.trim().isEmpty()) {
            java.util.List<Integer> rutsEncontrados = getRutsByFuncionarioName(nombreFuncionario);
            if (!rutsEncontrados.isEmpty()) {
                spec = spec.and(DecretoSpecification.byFuncionarioRutsIn(rutsEncontrados));
            } else {
                spec = spec.and((root, query, criteriaBuilder) -> criteriaBuilder.disjunction());
            }
        }
        return spec;
    }

    private DecretoConSolicitudesDTO mapDecretoToDto(Decreto decreto, Integer rut, Long idSolicitud) {
        List<SolicitudInfoDTO> solicitudInfos = decreto.getDecretoSolicitudes().stream()
                .filter(decretoSolicitud -> {
                    Solicitud solicitud = decretoSolicitud.getSolicitud();
                    boolean matchesRut = (rut == null || solicitud.getRut().equals(rut));
                    boolean matchesIdSolicitud = (idSolicitud == null || solicitud.getId().equals(idSolicitud));
                    return matchesRut && matchesIdSolicitud;
                })
                .map(decretoSolicitud -> {
                    Solicitud solicitud = decretoSolicitud.getSolicitud();
                    String funcionarioNombreDisplay = "No disponible";
                    try {
                        FuncionarioResponseApi funcionario = funcionarioService.getFuncionarioByRut(solicitud.getRut());
                        if (funcionario != null) {
                            funcionarioNombreDisplay = funcionario.getNombre() + " " + funcionario.getApellidoPaterno()
                                    + " " + funcionario.getApellidoMaterno();
                        }
                    } catch (Exception e) {
                        // Si la API de funcionario falla, simplemente no se pone el nombre.
                    }

                    String urlPdf = aprobacionRepository.findBySolicitud(solicitud)
                            .map(com.newsolicitudes.newsolicitudes.entities.Aprobacion::getUrlPdf)
                            .orElse(null);

                    return new SolicitudInfoDTO(solicitud.getId(), solicitud.getRut(), funcionarioNombreDisplay,
                            solicitud.getTipoSolicitud(), urlPdf);
                }).toList();

        return new DecretoConSolicitudesDTO(
                decreto.getId(),
                decreto.getFechaDecreto(),
                solicitudInfos);
    }

    @Override
    public String generarReporteSolicitudes(Long idDecreto, String template) {
        Decreto decreto = decretoRepository.findById(idDecreto)
                .orElseThrow(() -> new NotFoundException(DECRETO_NOT_FOUND + idDecreto));

        List<AprobacionList> datos = new ArrayList<>();
        for (DecretoSolicitud ds : decreto.getDecretoSolicitudes()) {
            Solicitud solicitud = ds.getSolicitud();
            FuncionarioResponseApi funcionario = funcionarioService.getFuncionarioByRut(solicitud.getRut());
            AprobacionList dto = mapper.maptoAprobacionList(solicitud, funcionario, decreto.getId());
            datos.add(dto);
        }

        String nombreTemplate = (template != null && !template.isBlank()) ? template : "aprobaciones";
        List<AprobacionList> listaOrdenada = ordenarAprobaciones(datos);
        return documentoDecretoService.generarDocumento(listaOrdenada, nombreTemplate);
    }

    private java.util.List<Integer> getRutsByFuncionarioName(String nombreFuncionario) {
        java.util.List<Integer> rutsEncontrados = new java.util.ArrayList<>();
        int pageNumber = 0;
        com.newsolicitudes.newsolicitudes.dto.SearchFuncionarioResponse response;
        do {
            response = apiExtFuncionarioService.buscarFuncionarioByNombre(nombreFuncionario, pageNumber);
            if (response != null && response.getFuncionarios() != null) {
                for (com.newsolicitudes.newsolicitudes.dto.FuncionarioDtoSearch funcionario : response
                        .getFuncionarios()) {
                    if (funcionario.getRut() != null) {
                        rutsEncontrados.add(funcionario.getRut());
                    }
                }
            }
            pageNumber++;
        } while (response != null && response.getCurrentPage() < response.getTotalPages() - 1);
        return rutsEncontrados;
    }
}