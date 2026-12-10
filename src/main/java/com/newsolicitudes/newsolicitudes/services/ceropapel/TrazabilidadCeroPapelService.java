package com.newsolicitudes.newsolicitudes.services.ceropapel;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.newsolicitudes.newsolicitudes.dto.TrazabilidadSubroganciaResponse;
import com.newsolicitudes.newsolicitudes.entities.SubroganciaCeroPapelTraza;
import com.newsolicitudes.newsolicitudes.repositories.SubroganciaCeroPapelTrazaRepository;
import com.newsolicitudes.newsolicitudes.repositories.SubroganciaRepository;

@Service
public class TrazabilidadCeroPapelService {
    private static final Logger LOG = LoggerFactory.getLogger(TrazabilidadCeroPapelService.class);
    public static final int TAMANO = 20;

    record Evento(Long subroganciaId, Instant registradaEn, String operacionId, String llamadaId,
            String origen, String etapa, String resultado, String codigo, Integer estadoHttp, Long duracionMs) {}

    private final SubroganciaRepository subrogancias;
    private final SubroganciaCeroPapelTrazaRepository trazas;
    private final TransactionTemplate escritura;

    public TrazabilidadCeroPapelService(SubroganciaRepository subrogancias, SubroganciaCeroPapelTrazaRepository trazas,
            PlatformTransactionManager transacciones) {
        this.subrogancias = subrogancias;
        this.trazas = trazas;
        this.escritura = new TransactionTemplate(transacciones);
        this.escritura.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Guarda después de liberar el bloqueo del registro local que necesita la clave foránea. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMPLETION, fallbackExecution = true)
    public void registrar(Evento evento) {
        try {
            escritura.executeWithoutResult(transaccion -> trazas.saveAndFlush(new SubroganciaCeroPapelTraza(
                    subrogancias.getReferenceById(evento.subroganciaId()),
                    new SubroganciaCeroPapelTraza.Datos(evento.registradaEn(), evento.operacionId(),
                            evento.llamadaId(), evento.origen(), evento.etapa(), evento.resultado(),
                            evento.codigo(), evento.estadoHttp(), evento.duracionMs()))));
        } catch (RuntimeException error) {
            LOG.warn("CeroPapel traza no guardada subroganciaLocal={} operacionId={} tipo={}",
                    evento.subroganciaId(), evento.operacionId(), error.getClass().getSimpleName());
        }
    }

    @Transactional(readOnly = true)
    public TrazabilidadSubroganciaResponse consultar(Long id, int pagina) {
        var subrogancia = subrogancias.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe la subrogancia."));
        var eventos = trazas.buscar(id, PageRequest.of(pagina, TAMANO, Sort.by(Sort.Direction.DESC, "id")));
        return new TrazabilidadSubroganciaResponse(id, subrogancia.getCeroPapelEstado(), subrogancia.getCeroPapelTareaId(),
                subrogancia.getCeroPapelSubroganciaId(), pagina, eventos.getTotalPages(), eventos.getContent());
    }
}
