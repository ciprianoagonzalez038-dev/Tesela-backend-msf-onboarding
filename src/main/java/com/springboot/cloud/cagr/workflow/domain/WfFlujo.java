package com.springboot.cloud.cagr.workflow.domain;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Definicion logica de un proceso del motor de workflow (ej. onboarding de
 * usuarios). Es la raiz del proceso; las versiones ejecutables viven en
 * {@link WfFlujoVersion}.
 */
@Entity
@Table(name = "wf_flujo")
@Getter
@Setter
@NoArgsConstructor
public class WfFlujo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "codigo", length = 60, nullable = false)
    private String codigo;

    @Column(name = "nombre", length = 200, nullable = false)
    private String nombre;

    @Column(name = "descripcion", length = 500)
    private String descripcion;

    /**
     * Id de la fila raiz en {@code listados} que contiene los estados de
     * instancia de este proceso (ej. 13 = ESTADOS_ONBOARDING). FK simple: la
     * tabla {@code listados} pertenece a otro dominio (ms-lista) y no se
     * mapea como asociacion.
     */
    @Column(name = "catalogo_estados_root_id", nullable = false)
    private Long catalogoEstadosRootId;

    @Column(name = "activo", nullable = false)
    private Boolean activo;

    /** Puesto por MySQL ({@code DEFAULT CURRENT_TIMESTAMP(6)}); no editable desde Java. */
    @Column(name = "creado_en", insertable = false, updatable = false)
    private LocalDateTime creadoEn;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WfFlujo other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
