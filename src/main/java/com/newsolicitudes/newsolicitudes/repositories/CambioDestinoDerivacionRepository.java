package com.newsolicitudes.newsolicitudes.repositories;

import java.util.List;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import com.newsolicitudes.newsolicitudes.entities.CambioDestinoDerivacion;

public interface CambioDestinoDerivacionRepository extends JpaRepository<CambioDestinoDerivacion, Long> {
    @EntityGraph(attributePaths = {"anterior", "nueva"})
    List<CambioDestinoDerivacion> findByNuevaSolicitudIdOrderByFechaAscIdAsc(Long solicitudId);
}
