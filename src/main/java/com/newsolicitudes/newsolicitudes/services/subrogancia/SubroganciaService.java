package com.newsolicitudes.newsolicitudes.services.subrogancia;

import java.time.LocalDate;
import java.util.List;

import com.newsolicitudes.newsolicitudes.dto.BuzonSubrogado;
import com.newsolicitudes.newsolicitudes.dto.SubroganciaRequest;

public interface SubroganciaService {

    Long createSubrogancia(SubroganciaRequest request, LocalDate fechaInicio, LocalDate fechaFin, Long idDepto);

    Long createSubrogancia(SubroganciaRequest request, LocalDate fechaInicio, LocalDate fechaFin,
            Long idDepto, com.newsolicitudes.newsolicitudes.services.ceropapel.SubroganciaCeroPapelEvent.Origen origen);

    List<BuzonSubrogado> buscarBuzonesActivos(Integer rut);

    void borrarSubrogancia(Long idSubrogancia);

}
