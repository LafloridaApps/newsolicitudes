package com.newsolicitudes.newsolicitudes.repositories;

import com.newsolicitudes.newsolicitudes.entities.Derivacion;
import com.newsolicitudes.newsolicitudes.entities.Solicitud;

import org.springframework.data.domain.Page;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import jakarta.persistence.LockModeType;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DerivacionRepository extends JpaRepository<Derivacion, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT d FROM Derivacion d WHERE d.id = :id AND (
                d.estadoDerivacion IS NULL OR
                d.estadoDerivacion <> com.newsolicitudes.newsolicitudes.entities.Derivacion.EstadoDerivacion.ANULADA
            )
            """)
    Optional<Derivacion> bloquearPorId(@Param("id") Long id);

    Optional<Derivacion> findFirstBySolicitudIdOrderByIdDesc(Long solicitudId);

    interface EstadoVigente {
        Long getId();
        Long getIdDepto();
        Derivacion.EstadoDerivacion getEstadoDerivacion();
        Solicitud.EstadoSolicitud getEstadoSolicitud();
    }

    @Query("""
            SELECT d.id AS id, d.idDepto AS idDepto, d.estadoDerivacion AS estadoDerivacion,
                   s.estado AS estadoSolicitud
            FROM Derivacion d JOIN d.solicitud s
            WHERE s.id = :solicitudId ORDER BY d.id DESC
            """)
    List<EstadoVigente> buscarEstadoVigente(@Param("solicitudId") Long solicitudId, Pageable limite);

    @Query("SELECT d FROM Derivacion d LEFT JOIN EntradaDerivacion e ON d.id = e.derivacion.id WHERE d.idDepto IN :deptoIds AND e.id IS NULL AND NOT EXISTS (SELECT c.id FROM CambioDestinoDerivacion c WHERE c.anterior.id = d.id) AND (:year IS NULL OR YEAR(d.solicitud.fechaSolicitud) = :year) ORDER BY d.solicitud.id DESC")
    Page<Derivacion> findUnreadByIdDeptoIn(@Param("deptoIds") List<Long> deptoIds, @Param("year") Integer year, Pageable pageable);

    List<Derivacion> findByIdDepto(Long idDepto);

    List<Derivacion> findBySolicitudId(Long solicitudId);

    Page<Derivacion> findByIdDepto(Long idDepto, Pageable pageable);

    @Query("SELECT d FROM Derivacion d WHERE d.idDepto IN :idDeptos AND NOT EXISTS (SELECT c.id FROM CambioDestinoDerivacion c WHERE c.anterior.id = d.id) AND (:year IS NULL OR YEAR(d.solicitud.fechaSolicitud) = :year) ORDER BY d.solicitud.id DESC")
    Page<Derivacion> findByIdDeptoIn(@Param("idDeptos") List<Long> idDeptos, @Param("year") Integer year, Pageable pageable);

    @Query("""
            SELECT d FROM Derivacion d JOIN d.solicitud s
            WHERE d.idDepto IN :idDeptos
                AND NOT EXISTS (SELECT c.id FROM CambioDestinoDerivacion c WHERE c.anterior.id = d.id)
                AND (:noLeidas = false OR NOT EXISTS (
                    SELECT e.id FROM EntradaDerivacion e WHERE e.derivacion.id = d.id))
                AND (:inicioAnio IS NULL OR s.fechaSolicitud >= :inicioAnio)
                AND (:finAnio IS NULL OR s.fechaSolicitud < :finAnio)
                AND (:fechaInicio IS NULL OR s.fechaInicio >= :fechaInicio)
                AND (:fechaTermino IS NULL OR s.fechaTermino <= :fechaTermino)
                AND (:filtrarRut = false OR s.rut IN :ruts)
            ORDER BY s.id DESC, d.id DESC
            """)
    Page<Derivacion> filtrarBandeja(@Param("idDeptos") List<Long> idDeptos, @Param("noLeidas") boolean noLeidas,
            @Param("inicioAnio") LocalDate inicioAnio, @Param("finAnio") LocalDate finAnio,
            @Param("fechaInicio") LocalDate fechaInicio, @Param("fechaTermino") LocalDate fechaTermino,
            @Param("filtrarRut") boolean filtrarRut, @Param("ruts") List<Integer> ruts, Pageable pageable);

    List<Derivacion> findByIdDeptoIn(List<Long> idDeptos);

    List<Derivacion> findBySolicitudIdOrderByFechaDerivacionDesc(Long solicitudId);

    List<Derivacion> findBySolicitudIdOrderByFechaDerivacionDescIdDesc(Long solicitudId);

    Optional<Derivacion> findTopBySolicitudIdAndIdDeptoOrderByFechaDerivacionDesc(Long solicitudId, Long idDepto);

    @Query("SELECT DISTINCT d.solicitud.id FROM Derivacion d WHERE d.idDepto IN :deptoIds AND d.solicitud.estado = com.newsolicitudes.newsolicitudes.entities.Solicitud.EstadoSolicitud.PENDIENTE AND d.estadoDerivacion = com.newsolicitudes.newsolicitudes.entities.Derivacion.EstadoDerivacion.PENDIENTE")
    List<Long> findSolicitudIdsByDeptoIdsAndEstadoPendiente(@Param("deptoIds") List<Long> deptoIds);

    List<Derivacion> findBySolicitud(Solicitud solicitud);

    @EntityGraph(attributePaths = "entrada")
    List<Derivacion> findBySolicitudIdInOrderByFechaDerivacionAscIdAsc(List<Long> ids);
}
