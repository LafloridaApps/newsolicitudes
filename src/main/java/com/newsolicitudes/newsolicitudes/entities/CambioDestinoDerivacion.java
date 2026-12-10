package com.newsolicitudes.newsolicitudes.entities;

import java.time.LocalDateTime;

import com.newsolicitudes.newsolicitudes.utlils.FechaUtils;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;

@Entity
public class CambioDestinoDerivacion {
    @Id
    private Long id;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "derivacion_nueva_id")
    private Derivacion nueva;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "derivacion_anterior_id", unique = true)
    private Derivacion anterior;

    @Column(nullable = false, length = 20)
    private String rutOperador;

    @Column(nullable = false)
    private LocalDateTime fecha;

    private LocalDateTime fechaRecepcionAnterior;
    private Integer rutRecepcionAnterior;

    protected CambioDestinoDerivacion() { }

    public CambioDestinoDerivacion(Derivacion anterior, Derivacion nueva, String rutOperador,
            EntradaDerivacion entrada) {
        this.anterior = anterior;
        this.nueva = nueva;
        this.rutOperador = rutOperador;
        this.fecha = FechaUtils.getCurrentDateTime();
        if (entrada != null) {
            this.fechaRecepcionAnterior = entrada.getTimestamp();
            this.rutRecepcionAnterior = entrada.getRut();
        }
    }

    public Derivacion getAnterior() { return anterior; }
    public Derivacion getNueva() { return nueva; }
    public String getRutOperador() { return rutOperador; }
    public LocalDateTime getFecha() { return fecha; }
    public LocalDateTime getFechaRecepcionAnterior() { return fechaRecepcionAnterior; }
    public Integer getRutRecepcionAnterior() { return rutRecepcionAnterior; }
}
