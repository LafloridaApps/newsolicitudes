package com.newsolicitudes.newsolicitudes.repositories;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import com.newsolicitudes.newsolicitudes.dto.BuzonSubrogado;
import com.newsolicitudes.newsolicitudes.entities.Subrogancia;

public interface SubroganciaRepository extends JpaRepository<Subrogancia, Long>, JpaSpecificationExecutor<Subrogancia> {

        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select s from Subrogancia s where s.id = :id")
        Optional<Subrogancia> findForUpdate(@Param("id") Long id);

        boolean existsByIdNotAndJefeDepartamentoAndIdDeptoAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(
                        Long id, Integer jefeDepartamento, Long idDepto, LocalDate fin, LocalDate inicio);

        Optional<Subrogancia> findBySolicitudId(Long solicitudId);

        List<Subrogancia> findByJefeDepartamentoAndIdDeptoAndFechaInicioAndFechaFin(
                        Integer jefeDepartamento, Long idDepto, LocalDate fechaInicio, LocalDate fechaFin);

        List<Subrogancia> findByIdDepto(Long idDepto);

        List<Subrogancia> findBySubrogante(Integer subrogante);

        @Query("""
                        select new com.newsolicitudes.newsolicitudes.dto.BuzonSubrogado(s.idDepto, max(s.fechaFin))
                        from Subrogancia s
                        where s.subrogante = :rut and s.fechaInicio <= :hoy and s.fechaFin >= :hoy
                        group by s.idDepto
                        order by s.idDepto
                        """)
        List<BuzonSubrogado> buscarBuzonesActivos(@Param("rut") Integer rut, @Param("hoy") LocalDate hoy);

        List<Subrogancia> findBySubroganteAndFechaInicio(Integer subrogante, LocalDate fechaInicio);

        List<Subrogancia> findByJefeDepartamento(Integer jefe);

        Optional<Subrogancia> findFirstByJefeDepartamentoAndFechaInicioBetween(Integer subrogante, LocalDate desde,
                        LocalDate hasta);

        List<Subrogancia> findBySubroganteAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(Integer subrogante,
                        LocalDate fecha, LocalDate fecha2);

        List<Subrogancia> findByJefeDepartamentoAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(Integer jefe,
                        LocalDate fecha, LocalDate fecha2);

        boolean existsBySubroganteAndFechaInicioLessThanEqual(Integer subrogante, LocalDate fecha);

        boolean existsBySubroganteAndFechaInicioGreaterThanEqual(Integer subrogante, LocalDate fecha);

        boolean existsBySubroganteAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(
                        Integer rut,
                        LocalDate fechaInicio,
                        LocalDate fechaTermino);

        Optional<Subrogancia> findFirstByJefeDepartamentoAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(
                        Integer jefe, LocalDate fechaTermino, LocalDate fechaInicio);

        @Query(value = """
                        select * from subrogancia
                        where jefe_departamento =:jefeDepartamento  and id_depto=:depto
                        AND (fecha_inicio <= :fechaFin)
                          AND (fecha_fin >= :fechaInicio) """, nativeQuery = true)
        Optional<Subrogancia>  existeSubrogancia(Integer jefeDepartamento, LocalDate fechaInicio, LocalDate fechaFin, Long depto);

    List<Subrogancia> findBySubroganteInAndFechaInicioLessThanEqualAndFechaFinGreaterThanEqual(
            List<Integer> firmantes, LocalDate hasta, LocalDate desde);
}
