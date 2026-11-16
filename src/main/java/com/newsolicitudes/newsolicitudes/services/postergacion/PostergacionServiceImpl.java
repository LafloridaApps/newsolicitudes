package com.newsolicitudes.newsolicitudes.services.postergacion;

import com.newsolicitudes.newsolicitudes.dto.AprobacionRequest;
import com.newsolicitudes.newsolicitudes.services.aprobacion.AprobacionService;
import com.newsolicitudes.newsolicitudes.services.derivacion.DerivacionService;
import org.springframework.stereotype.Service;
import com.newsolicitudes.newsolicitudes.exceptions.SolicitudException;
import org.springframework.transaction.annotation.Transactional;

import com.newsolicitudes.newsolicitudes.entities.Derivacion;
import com.newsolicitudes.newsolicitudes.entities.Postergacion;
import com.newsolicitudes.newsolicitudes.entities.Solicitud;
import com.newsolicitudes.newsolicitudes.entities.Solicitud.EstadoSolicitud;
import com.newsolicitudes.newsolicitudes.repositories.PostergacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.SolicitudRepository;
import com.newsolicitudes.newsolicitudes.utlils.FechaUtils;
import com.newsolicitudes.newsolicitudes.utlils.RepositoryUtils;

@Service
public class PostergacionServiceImpl implements PostergacionService {

    private final DerivacionService derivacionService;
    private final AprobacionService aprobacionService;

    private final PostergacionRepository postergacionRepository;

    private final SolicitudRepository solicitudRepository;


    public PostergacionServiceImpl(PostergacionRepository postergacionRepository,
            SolicitudRepository solicitudRepository,
            DerivacionService derivacionService,
            AprobacionService aprobacionService) {
        this.derivacionService = derivacionService;
        this.aprobacionService = aprobacionService;
        this.postergacionRepository = postergacionRepository;
        this.solicitudRepository = solicitudRepository;
    }

    @Override
    @Transactional
    public void createPostergacion(Long idSolicitud, String motivo, Integer postergadoPor) {

        if (motivo == null || motivo.isBlank() || motivo.trim().length() > 255) {
            throw new SolicitudException("Debe indicar un motivo de entre 1 y 255 caracteres");
        }
        Solicitud solicitud = RepositoryUtils.findOrThrow(solicitudRepository.findById(idSolicitud),
                String.format("No se encuentra la solicitud %d", idSolicitud));

        Derivacion derivacion = solicitud.getDerivaciones().stream()
                .filter(d -> d.getEstadoDerivacion().equals(Derivacion.EstadoDerivacion.PENDIENTE))
                .findFirst()
                .orElseThrow(() -> new SolicitudException("No se encuentra una derivación pendiente"));

        if (solicitud.getEstado() != EstadoSolicitud.PENDIENTE) {
            throw new SolicitudException("La solicitud no admite postergación");
        }
        if (derivacion.getEntrada() == null
                || !java.util.Objects.equals(derivacion.getEntrada().getRut(), postergadoPor)) {
            throw new SolicitudException("Debe recepcionar la solicitud antes de postergarla");
        }

        solicitud.setEstado(EstadoSolicitud.POSTERGADA);

        Postergacion postergacion = new Postergacion();
        postergacion.setSolicitud(solicitud);
        postergacion.setFechaPostergacion(FechaUtils.fechaActual());
        postergacion.setGlosa(motivo.trim());
        postergacion.setRutPostergacion(postergadoPor);

        postergacionRepository.save(postergacion);
        solicitudRepository.save(solicitud);
        if (derivacion.getTipo() == Derivacion.TipoDerivacion.FIRMA) {
            AprobacionRequest firma = new AprobacionRequest();
            firma.setIdDerivacion(derivacion.getId());
            firma.setAprobadoPor(postergadoPor);
            aprobacionService.aprobarSolicitud(firma);
        } else {
            derivacionService.crearSiguienteDerivacion(derivacion.getId(), postergadoPor);
        }

    }

}
