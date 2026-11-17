package com.springboot.cloud.cagr.workflow.domain;

import java.time.LocalDateTime;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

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
 * Resultado del proceso ETL que consolida las salidas de todos los pasos de
 * una {@link PrInstancia} y las lleva a las tablas normalizadas del
 * dominio.
 */
@Entity
@Table(name = "pr_consolidacion")
@Getter
@Setter
@NoArgsConstructor
public class PrConsolidacion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "instancia_id", nullable = false)
    private PrInstancia instancia;

    /** FK simple a {@code listados(id)}, SIN CHECK de root (misma nota que {@code WfNodo.estadoEntradaId}). */
    @Column(name = "estado_id", nullable = false)
    private Long estadoId;

    /**
     * Columna redundante del FK compuesto contra {@code listados(id, id_root)},
     * fija en 46 (ESTADOS_CONSOLIDACION) por CHECK de base de datos.
     */
    @Column(name = "estado_root_id", nullable = false, insertable = true, updatable = false)
    private Long estadoRootId;

    @Column(name = "intentos", nullable = false)
    private Integer intentos;

    /** Ensamblado de las salidas de los pasos segun el {@code target_path} declarado en cada nodo. */
    @Column(name = "payload_consolidado")
    @JdbcTypeCode(SqlTypes.JSON)
    private String payloadConsolidado;

    /**
     * Mapa de IDs generados en las tablas destino, ej. {@code {"usuario": 4471}}.
     * Permite que un reintento tras fallo parcial haga upsert en vez de
     * duplicar registros.
     */
    @Column(name = "entidades_creadas")
    @JdbcTypeCode(SqlTypes.JSON)
    private String entidadesCreadas;

    @Column(name = "ejecutado_en")
    private LocalDateTime ejecutadoEn;

    @Column(name = "error_detalle", length = 2000)
    private String errorDetalle;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PrConsolidacion other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
