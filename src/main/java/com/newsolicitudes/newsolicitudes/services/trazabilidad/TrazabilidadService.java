package com.newsolicitudes.newsolicitudes.services.trazabilidad;

import java.util.List;
import java.util.Map;

import com.newsolicitudes.newsolicitudes.dto.Trazabilidad;
import com.newsolicitudes.newsolicitudes.entities.Aprobacion;
import com.newsolicitudes.newsolicitudes.entities.Solicitud;

public interface TrazabilidadService {
    Map<Long, List<Trazabilidad>> construirTrazabilidad(List<Solicitud> solicitudes, Map<Long, Aprobacion> aprobaciones);
}
