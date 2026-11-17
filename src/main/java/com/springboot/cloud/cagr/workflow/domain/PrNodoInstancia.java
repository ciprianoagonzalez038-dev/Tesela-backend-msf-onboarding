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
 * Historial de ejecucion de cada {@link WfNodo} dentro de una
 * {@link PrInstancia}. Cada intento genera una fila nueva (ver
 * {@code secuencia}); nunca se sobrescribe un intento previo.
 */
@Entity
@Table(name = "pr_nodo_instancia")
@Getter
@Setter
@NoArgsConstructor
public class PrNodoInstancia {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "instancia_id", nullable = false)
    private PrInstancia instancia;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "nodo_id", nullable = false)
    private WfNodo nodo;

    /**
     * Numero de intento del paso. Un paso reintentado genera una fila NUEVA
     * con {@code secuencia + 1}, conservando el historial completo. El
     * estado vigente de un nodo es el de la fila con mayor secuencia.
     */
    @Column(name = "secuencia", nullable = false)
    private Short secuencia;

    /** FK simple a {@code listados(id)}, SIN CHECK de root (misma nota que {@code WfNodo.estadoEntradaId}). */
    @Column(name = "estado_id", nullable = false)
    private Long estadoId;

    /**
     * Columna redundante del FK compuesto contra {@code listados(id, id_root)},
     * fija en 38 (ESTADOS_NODO_INSTANCIA) por CHECK de base de datos.
     */
    @Column(name = "estado_root_id", nullable = false, insertable = true, updatable = false)
    private Long estadoRootId;

    @Column(name = "intentos", nullable = false)
    private Integer intentos;

    /** Datos que el motor entrego a la pantalla, construidos segun el mapeo declarado en {@code WfNodo.configJson}. */
    @Column(name = "entrada_json")
    @JdbcTypeCode(SqlTypes.JSON)
    private String entradaJson;

    /** Datos que la pantalla devolvio. ES LA FUENTE DE VERDAD de todo lo capturado en el flujo. */
    @Column(name = "salida_json")
    @JdbcTypeCode(SqlTypes.JSON)
    private String salidaJson;

    @Column(name = "iniciado_en")
    private LocalDateTime iniciadoEn;

    @Column(name = "completado_en")
    private LocalDateTime completadoEn;

    @Column(name = "expira_en")
    private LocalDateTime expiraEn;

    @Column(name = "error_codigo", length = 60)
    private String errorCodigo;

    @Column(name = "error_detalle", length = 1000)
    private String errorDetalle;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PrNodoInstancia other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
