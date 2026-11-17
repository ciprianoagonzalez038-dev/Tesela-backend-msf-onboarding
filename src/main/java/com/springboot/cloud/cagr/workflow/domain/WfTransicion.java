package com.springboot.cloud.cagr.workflow.domain;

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
 * Transicion condicional explicita entre dos {@link WfNodo} de la misma
 * {@link WfFlujoVersion}. Prevista para bifurcaciones futuras; en la
 * primera fase el recorrido sigue el orden del arbol en profundidad
 * ({@code WfNodo.orden}) y esta tabla permanece vacia.
 */
@Entity
@Table(name = "wf_transicion")
@Getter
@Setter
@NoArgsConstructor
public class WfTransicion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "flujo_version_id", nullable = false)
    private WfFlujoVersion flujoVersion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "nodo_origen_id", nullable = false)
    private WfNodo nodoOrigen;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "nodo_destino_id", nullable = false)
    private WfNodo nodoDestino;

    /**
     * Expresion booleana evaluada por el motor para decidir si esta
     * transicion aplica. Formato/lenguaje de evaluacion a definir cuando se
     * implemente bifurcacion condicional. {@code @Lob} mapea a TINYTEXT por
     * defecto en este dialecto; se usa {@code columnDefinition} explicito
     * para que coincida con la columna real (TEXT).
     */
    @Column(name = "condicion_expr", columnDefinition = "TEXT")
    private String condicionExpr;

    @Column(name = "orden_evaluacion", nullable = false)
    private Integer ordenEvaluacion;

    /** Marca la transicion a tomar si ninguna otra condicion aplica. */
    @Column(name = "es_default", nullable = false)
    private Boolean esDefault;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WfTransicion other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
