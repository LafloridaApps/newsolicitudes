package com.newsolicitudes.newsolicitudes.repositories;

import java.util.List;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import com.newsolicitudes.newsolicitudes.entities.Anulacion;

public interface AnulacionRepository extends JpaRepository<Anulacion, Long> {

    @EntityGraph(attributePaths = "solicitudAnulacion")
    List<Anulacion> findBySolicitudIdIn(List<Long> ids);
}
