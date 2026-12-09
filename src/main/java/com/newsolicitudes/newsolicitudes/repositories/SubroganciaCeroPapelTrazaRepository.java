package com.newsolicitudes.newsolicitudes.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.newsolicitudes.newsolicitudes.dto.TrazabilidadSubroganciaResponse.Evento;
import com.newsolicitudes.newsolicitudes.entities.SubroganciaCeroPapelTraza;

public interface SubroganciaCeroPapelTrazaRepository extends JpaRepository<SubroganciaCeroPapelTraza, Long> {
    @Query("""
            select a.id as id, a.registradaEn as registradaEn, a.operacionId as operacionId,
                   a.llamadaId as llamadaId, a.origen as origen, a.etapa as etapa,
                   a.resultado as resultado, a.codigo as codigo, a.estadoHttp as estadoHttp,
                   a.duracionMs as duracionMs
            from SubroganciaCeroPapelTraza a where a.subrogancia.id = :id
            """)
    Page<Evento> buscar(@Param("id") Long id, Pageable pagina);
}
