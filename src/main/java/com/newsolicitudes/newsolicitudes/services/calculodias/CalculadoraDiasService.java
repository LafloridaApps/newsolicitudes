package com.newsolicitudes.newsolicitudes.services.calculodias;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.util.Set;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Service;

import com.newsolicitudes.newsolicitudes.dto.SolicitudRequest;
import com.newsolicitudes.newsolicitudes.exceptions.SolicitudException;
import com.newsolicitudes.newsolicitudes.repositories.FeriadoRepository;

@Service
public class CalculadoraDiasService {

    private final FeriadoRepository feriadoRepository;

    public CalculadoraDiasService(FeriadoRepository feriadoRepository) {
        this.feriadoRepository = feriadoRepository;
    }

    public double calcularDias(SolicitudRequest request) {
        if (request.isDiasCorridos()) {
            return calcularDiasCorridos(request);
        }
        String tipo = request.getTipoSolicitud();
        boolean administrativo = "ADMINISTRATIVO".equalsIgnoreCase(tipo);
        if (!administrativo && !"FERIADO".equalsIgnoreCase(tipo)) {
            return 0;
        }

        LocalDate inicio = request.getFechaInicio();
        LocalDate fin = request.getFechaFin();
        contarDiasCorridos(inicio, fin);
        // Se necesitan los feriados posteriores al rango para hallar la última jornada hábil.
        LocalDate finCalendario = administrativo && fin.getMonth() == Month.DECEMBER ? fin.withDayOfMonth(31) : fin;
        Set<LocalDate> feriados = feriadoRepository.buscarFechas(inicio, finCalendario);
        return calcularHabiles(request, feriados, administrativo);
    }

    private double calcularDiasCorridos(SolicitudRequest request) {
        long dias = contarDiasCorridos(request.getFechaInicio(), request.getFechaFin());
        if (!"ADMINISTRATIVO".equalsIgnoreCase(request.getTipoSolicitud())) {
            return (double) dias;
        }

        double ajusteInicio = "PM".equals(request.getJornadaInicio()) ? 0.5 : 0;
        double ajusteFin = "AM".equals(request.getJornadaTermino()) ? 0.5 : 0;
        return dias - ajusteInicio - ajusteFin;
    }

    public long contarDiasCorridos(LocalDate inicio, LocalDate fin) {
        if (inicio == null || fin == null || fin.isBefore(inicio)) {
            throw new SolicitudException("El rango de fechas de la solicitud no es válido.");
        }
        return ChronoUnit.DAYS.between(inicio, fin) + 1;
    }

    private double calcularHabiles(SolicitudRequest request, Set<LocalDate> feriados, boolean administrativo) {
        LocalDate inicio = request.getFechaInicio();
        LocalDate fin = request.getFechaFin();
        double dias = 0;
        boolean incluyeMediaJornada = false;
        for (LocalDate fecha = inicio; !fecha.isAfter(fin); fecha = fecha.plusDays(1)) {
            double jornada = valorJornada(fecha, feriados, administrativo);
            dias += jornada;
            incluyeMediaJornada |= jornada == 0.5;
        }
        if (!administrativo) {
            return dias;
        }
        if (incluyeMediaJornada) {
            return ajustarJornadas(request, feriados, dias);
        }
        boolean mismaJornada = request.getJornadaInicio().equalsIgnoreCase(request.getJornadaTermino());
        if (inicio.equals(fin)) {
            return mismaJornada ? 0.5 : 1;
        }
        return mismaJornada ? dias - 0.5 : dias;
    }

    private double ajustarJornadas(SolicitudRequest request, Set<LocalDate> feriados, double dias) {
        double inicio = valorJornada(request.getFechaInicio(), feriados, true);
        double fin = valorJornada(request.getFechaFin(), feriados, true);
        if ("PM".equalsIgnoreCase(request.getJornadaInicio()) && inicio > 0) {
            dias -= 0.5;
        }
        if ("AM".equalsIgnoreCase(request.getJornadaTermino()) && fin == 1) {
            dias -= 0.5;
        }
        return dias;
    }

    private double valorJornada(LocalDate fecha, Set<LocalDate> feriados, boolean administrativo) {
        if (!esDiaHabil(fecha, feriados)) {
            return 0;
        }
        if (!administrativo || fecha.getMonth() != Month.DECEMBER || fecha.getDayOfMonth() == 25) {
            return 1;
        }
        LocalDate limite = fecha.getDayOfMonth() < 25 ? fecha.withDayOfMonth(25)
                : fecha.withDayOfMonth(31).plusDays(1);
        for (LocalDate posterior = fecha.plusDays(1); posterior.isBefore(limite); posterior = posterior.plusDays(1)) {
            if (esDiaHabil(posterior, feriados)) {
                return 1;
            }
        }
        return 0.5;
    }

    private boolean esDiaHabil(LocalDate fecha, Set<LocalDate> feriados) {
        DayOfWeek dia = fecha.getDayOfWeek();
        return dia != DayOfWeek.SATURDAY && dia != DayOfWeek.SUNDAY
                && !feriados.contains(fecha);
    }
}
