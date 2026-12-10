package com.newsolicitudes.newsolicitudes.entities;

import java.time.Instant;

import jakarta.persistence.*;

@Entity
@Table(name = "subrogancia_ceropapel_traza", indexes =
        @Index(name = "ix_traza_ceropapel_subrogancia_id", columnList = "subrogancia_id,id"))
public class SubroganciaCeroPapelTraza {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "subrogancia_id", foreignKey = @ForeignKey(name = "fk_traza_ceropapel_subrogancia"))
    @org.hibernate.annotations.OnDelete(action = org.hibernate.annotations.OnDeleteAction.CASCADE)
    private Subrogancia subrogancia;

    @Column(name = "registrada_en", nullable = false)
    private Instant registradaEn;
    @Column(length = 36, nullable = false)
    private String operacionId;
    @Column(length = 36)
    private String llamadaId;
    @Column(length = 32, nullable = false)
    private String origen;
    @Column(length = 64, nullable = false)
    private String etapa;
    @Column(length = 32, nullable = false)
    private String resultado;
    @Column(length = 64)
    private String codigo;
    private Integer estadoHttp;
    private Long duracionMs;

    protected SubroganciaCeroPapelTraza() {}

    public record Datos(Instant registradaEn, String operacionId, String llamadaId, String origen,
            String etapa, String resultado, String codigo, Integer estadoHttp, Long duracionMs) {}

    public SubroganciaCeroPapelTraza(Subrogancia subrogancia, Datos datos) {
        this.subrogancia = subrogancia;
        this.registradaEn = datos.registradaEn();
        this.operacionId = datos.operacionId();
        this.llamadaId = datos.llamadaId();
        this.origen = datos.origen();
        this.etapa = datos.etapa();
        this.resultado = datos.resultado();
        this.codigo = datos.codigo();
        this.estadoHttp = datos.estadoHttp();
        this.duracionMs = datos.duracionMs();
    }

    public Long getId() {
        return id;
    }

    public Subrogancia getSubrogancia() {
        return subrogancia;
    }

    public Instant getRegistradaEn() {
        return registradaEn;
    }

    public String getOperacionId() {
        return operacionId;
    }

    public String getLlamadaId() {
        return llamadaId;
    }

    public String getOrigen() {
        return origen;
    }

    public String getEtapa() {
        return etapa;
    }

    public String getResultado() {
        return resultado;
    }

    public String getCodigo() {
        return codigo;
    }

    public Integer getEstadoHttp() {
        return estadoHttp;
    }

    public Long getDuracionMs() {
        return duracionMs;
    }
}
