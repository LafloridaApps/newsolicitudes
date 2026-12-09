package com.newsolicitudes.newsolicitudes.services.subrogancia;

import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;
import com.newsolicitudes.newsolicitudes.services.ceropapel.SubroganciaCeroPapelEvent;

import com.newsolicitudes.newsolicitudes.dto.BuzonSubrogado;
import com.newsolicitudes.newsolicitudes.dto.SubroganciaRequest;
import com.newsolicitudes.newsolicitudes.entities.Subrogancia;
import com.newsolicitudes.newsolicitudes.exceptions.SubroganciaException;
import com.newsolicitudes.newsolicitudes.repositories.SubroganciaRepository;
import com.newsolicitudes.newsolicitudes.utlils.FechaUtils;

@Service
public class SubroganciaServiceImpl implements SubroganciaService {

        private final SubroganciaRepository subroganciaRepository;

        private final ApplicationEventPublisher events;

        public SubroganciaServiceImpl(SubroganciaRepository subroganciaRepository, ApplicationEventPublisher events) {
                this.subroganciaRepository = subroganciaRepository;
                this.events = events;

        }

        @Override
        @Transactional
        public Long createSubrogancia(SubroganciaRequest request, LocalDate fechaInicio, LocalDate fechaFin,
                        Long idDepto) {
                return guardarSubrogancia(request, fechaInicio, fechaFin, idDepto,
                                SubroganciaCeroPapelEvent.Origen.MANUAL);
        }

        @Override
        @Transactional
        public Long createSubrogancia(SubroganciaRequest request, LocalDate fechaInicio, LocalDate fechaFin,
                        Long idDepto, SubroganciaCeroPapelEvent.Origen origen) {
                return guardarSubrogancia(request, fechaInicio, fechaFin, idDepto, origen);
        }

        private Long guardarSubrogancia(SubroganciaRequest request, LocalDate fechaInicio, LocalDate fechaFin,
                        Long idDepto, SubroganciaCeroPapelEvent.Origen origen) {
                if (tieneSubroganciaPeriodo(request.getRutJefe(), fechaInicio, fechaFin, idDepto)) {
                        throw new SubroganciaException("Ya existe una subrogancia para este rut en el período dado");
                }

                Subrogancia subrogancia = new Subrogancia(request.getRutSubrogante(), fechaInicio, fechaFin,
                                request.getRutJefe(),
                                idDepto);
                subrogancia.setCeroPapelEstado("PENDIENTE_ENVIO");
                subroganciaRepository.save(subrogancia);
                events.publishEvent(new SubroganciaCeroPapelEvent(subrogancia.getId(), origen));
                return subrogancia.getId();

        }

        private boolean tieneSubroganciaPeriodo(Integer rut, LocalDate fechaInicio, LocalDate fechaFin, Long idDepto) {

                return subroganciaRepository.existeSubrogancia(rut, fechaInicio, fechaFin, idDepto).isPresent();

        }

        @Override
        @Transactional(readOnly = true)
        public List<BuzonSubrogado> buscarBuzonesActivos(Integer rut) {
                LocalDate hoy = FechaUtils.fechaActual();
                return subroganciaRepository.buscarBuzonesActivos(rut, hoy);
        }

        @Override
        @Transactional
        public void borrarSubrogancia(Long idSubrogancia) {
                Subrogancia subrogancia = subroganciaRepository.findForUpdate(idSubrogancia).orElseThrow(() ->
                                new SubroganciaException(
                                        "No existe la subrogancia " + idSubrogancia));
                if (subrogancia.getCeroPapelReprogramacionId() != null) {
                        throw new SubroganciaException(
                                "La subrogancia tiene una reprogramación pendiente de conciliación");
                }

                subroganciaRepository.delete(subrogancia);
        }

}
