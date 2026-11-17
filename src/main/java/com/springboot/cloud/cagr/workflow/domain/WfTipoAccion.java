package com.springboot.cloud.cagr.workflow.domain;

import java.time.LocalDateTime;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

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
 * Catalogo de acciones automaticas (handler_key) disponibles para el wizard
 * de configuracion de flujos, espejo de {@link WfTipoPaso}.
 */
@Entity
@Table(name = "wf_tipo_accion")
@Getter
@Setter
@NoArgsConstructor
public class WfTipoAccion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** Clave que el motor despacha contra {@code StepActionRegistry}. Coincide con {@code wf_nodo_accion.handler_key}. */
    @Column(name = "handler_key", length = 80, nullable = false)
    private String handlerKey;

    @Column(name = "nombre_humano", length = 150, nullable = false)
    private String nombreHumano;

    @Column(name = "descripcion", length = 500, nullable = false)
    private String descripcion;

    /** FK compuesta a {@code listados(id, id_root)}, root=ESTADOS_DISPONIBILIDAD (mismo catalogo que WfTipoPaso). */
    @Column(name = "estado_id", nullable = false)
    private Long estadoId;

    @Column(name = "estado_root_id", nullable = false, insertable = true, updatable = false)
    private Long estadoRootId;

    /**
     * Array de codigos de MOMENTOS_ACCION (listados) en que esta accion tiene sentido, ej.
     * {@code ["AL_ENTRAR"]}. Informativo para el wizard, sin CHECK de base de datos ni
     * validacion de motor — verificado handler por handler antes del seed, no adivinado.
     */
    @Column(name = "momentos_permitidos", nullable = false)
    @JdbcTypeCode(SqlTypes.JSON)
    private String momentosPermitidos;

    @Column(name = "orden", nullable = false)
    private Integer orden;

    /** Puesto por MySQL ({@code DEFAULT CURRENT_TIMESTAMP(6)}); no editable desde Java. */
    @Column(name = "creado_en", insertable = false, updatable = false)
    private LocalDateTime creadoEn;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WfTipoAccion other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
