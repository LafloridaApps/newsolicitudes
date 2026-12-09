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

    public SubroganciaCeroPapelTraza(Subrogancia subrogancia, Instant registradaEn, String operacionId,
            String llamadaId, String origen, String etapa, String resultado, String codigo,
            Integer estadoHttp, Long duracionMs) {
        this.subrogancia = subrogancia;
        this.registradaEn = registradaEn;
        this.operacionId = operacionId;
        this.llamadaId = llamadaId;
        this.origen = origen;
        this.etapa = etapa;
        this.resultado = resultado;
        this.codigo = codigo;
        this.estadoHttp = estadoHttp;
        this.duracionMs = duracionMs;
    }
}
