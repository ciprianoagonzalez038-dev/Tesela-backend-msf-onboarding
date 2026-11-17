package com.springboot.cloud.cagr.workflow.domain;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Version concreta y publicable de un {@link WfFlujo}. {@code version} es un
 * entero incremental por flujo (1, 2, 3...). {@code estadoId}/{@code estadoRootId}
 * referencian el catalogo ESTADOS_FLUJO_VERSION ({@code listados.id_root = 34}):
 * BORRADOR / PUBLICADA / RETIRADA.
 */
@Entity
@Table(name = "wf_flujo_version")
@Getter
@Setter
@NoArgsConstructor
public class WfFlujoVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "flujo_id", nullable = false)
    private WfFlujo flujo;

    @Column(name = "version", nullable = false)
    private Integer version;

    /** FK simple a {@code listados(id)}, sin asociacion (dominio de otro microservicio). */
    @Column(name = "estado_id", nullable = false)
    private Long estadoId;

    /**
     * Columna redundante del FK compuesto contra {@code listados(id, id_root)},
     * fija en 34 (ESTADOS_FLUJO_VERSION) por CHECK de base de datos. El
     * codigo debe poblarla al insertar; no se actualiza despues.
     */
    @Column(name = "estado_root_id", nullable = false, insertable = true, updatable = false)
    private Long estadoRootId;

    @Column(name = "notas_cambio", length = 500)
    private String notasCambio;

    @Column(name = "creado_por", length = 100)
    private String creadoPor;

    @Column(name = "publicado_por", length = 100)
    private String publicadoPor;

    /** NULL mientras la version esta en BORRADOR; se puebla al publicar. */
    @Column(name = "publicado_en")
    private LocalDateTime publicadoEn;

    /** Puesto por MySQL ({@code DEFAULT CURRENT_TIMESTAMP(6)}); no editable desde Java. */
    @Column(name = "creado_en", insertable = false, updatable = false)
    private LocalDateTime creadoEn;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WfFlujoVersion other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
