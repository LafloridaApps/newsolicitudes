package com.newsolicitudes.newsolicitudes.repositories;

import java.time.LocalDate;
import java.util.Set;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.newsolicitudes.newsolicitudes.entities.Feriado;

public interface FeriadoRepository extends JpaRepository<Feriado, Long> {
    @Query("SELECT f.fecha FROM Feriado f WHERE f.fecha BETWEEN :inicio AND :fin")
    Set<LocalDate> buscarFechas(@Param("inicio") LocalDate inicio, @Param("fin") LocalDate fin);

}
