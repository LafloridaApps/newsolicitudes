package com.newsolicitudes.newsolicitudes.entities;

import java.time.LocalDate;
import java.util.List;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;

@Entity
public class Solicitud {

    // RUT de quien ingresó la solicitud; distinto del funcionario beneficiario.
    private Integer rutIngresadoPor;

    public Integer getRutIngresadoPor() {
        return rutIngresadoPor;
    }

    public void setRutIngresadoPor(Integer rutIngresadoPor) {
        this.rutIngresadoPor = rutIngresadoPor;
    }


    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Integer rut;

    private Long idDepto;

    @OneToMany(mappedBy = "solicitud")
    private List<Derivacion> derivaciones;

    

    private LocalDate fechaSolicitud;

    @Enumerated(EnumType.STRING)
    private EstadoSolicitud estado;

    private LocalDate fechaInicio;

    private LocalDate fechaTermino;

    private TipoSolicitud tipoSolicitud;

    private Double cantidadDias;

    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean diasCorridos;

    private Jornada jornadaInicio;
    private Jornada jornadaTermino;

    public enum TipoSolicitud {
        ADMINISTRATIVO,
        FERIADO
    }

    public enum EstadoSolicitud {
        PENDIENTE,
        APROBADA,
        POSTERGADA,
        DECRETADA,
        FORMULARIO_EN_RRHH,
        ANULADA
    }

    public enum Jornada {
        DIA,
        AM,
        PM
    }

    public boolean isDiasCorridos() {
        return diasCorridos;
    }

    public void setDiasCorridos(boolean diasCorridos) {
        this.diasCorridos = diasCorridos;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public LocalDate getFechaSolicitud() {
        return fechaSolicitud;
    }

    public void setFechaSolicitud(LocalDate fechaSolicitud) {
        this.fechaSolicitud = fechaSolicitud;
    }

    public LocalDate getFechaInicio() {
        return fechaInicio;
    }

    public void setFechaInicio(LocalDate fechaInicio) {
        this.fechaInicio = fechaInicio;
    }

    public LocalDate getFechaTermino() {
        return fechaTermino;
    }

    public void setFechaTermino(LocalDate fechaTermino) {
        this.fechaTermino = fechaTermino;
    }

    public TipoSolicitud getTipoSolicitud() {
        return tipoSolicitud;
    }

    public void setTipoSolicitud(TipoSolicitud tipoSolicitud) {
        this.tipoSolicitud = tipoSolicitud;
    }

    public EstadoSolicitud getEstado() {
        return estado;
    }

    public void setEstado(EstadoSolicitud estado) {
        this.estado = estado;
    }

    public Double getCantidadDias() {
        return cantidadDias;
    }

    public void setCantidadDias(Double cantidadDias) {
        this.cantidadDias = cantidadDias;
    }

    public Jornada getJornadaInicio() {
        return jornadaInicio;
    }

    public void setJornadaInicio(Jornada jornadaInicio) {
        this.jornadaInicio = jornadaInicio;
    }

    public Jornada getJornadaTermino() {
        return jornadaTermino;
    }

    public void setJornadaTermino(Jornada jornadaTermino) {
        this.jornadaTermino = jornadaTermino;
    }

    public List<Derivacion> getDerivaciones() {
        return derivaciones;
    }

    public void setDerivaciones(List<Derivacion> derivaciones) {
        this.derivaciones = derivaciones;
    }

    public Integer getRut() {
        return rut;
    }

    public void setRut(Integer rut) {
        this.rut = rut;
    }

    public Long getIdDepto() {
        return idDepto;
    }

    public void setIdDepto(Long idDepto) {
        this.idDepto = idDepto;
    }

    
}
