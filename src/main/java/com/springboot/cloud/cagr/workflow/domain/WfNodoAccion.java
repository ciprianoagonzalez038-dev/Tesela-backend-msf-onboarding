package com.springboot.cloud.cagr.workflow.domain;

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
 * Accion configurada sobre un {@link WfNodo}, disparada en un momento de su
 * ciclo de vida (catalogo MOMENTOS_ACCION, {@code listados.id_root = 54}).
 */
@Entity
@Table(name = "wf_nodo_accion")
@Getter
@Setter
@NoArgsConstructor
public class WfNodoAccion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "nodo_id", nullable = false)
    private WfNodo nodo;

    /** FK simple a {@code listados(id)}: AL_ENTRAR / AL_ENVIAR / AL_COMPLETAR / ... */
    @Column(name = "momento_id", nullable = false)
    private Long momentoId;

    /**
     * Columna redundante del FK compuesto contra {@code listados(id, id_root)},
     * fija en 54 (MOMENTOS_ACCION) por CHECK de base de datos.
     */
    @Column(name = "momento_root_id", nullable = false, insertable = true, updatable = false)
    private Long momentoRootId;

    /**
     * Identificador de la implementacion Java de {@code StepActionHandler}
     * que ejecuta la logica especifica; el motor lo resuelve contra un
     * registro en memoria. La base de datos nunca ejecuta nada.
     */
    @Column(name = "handler_key", length = 80, nullable = false)
    private String handlerKey;

    @Column(name = "orden", nullable = false)
    private Integer orden;

    /** Si es {@code true}, un fallo de este handler impide avanzar el nodo. */
    @Column(name = "bloqueante", nullable = false)
    private Boolean bloqueante;

    @Column(name = "config_json")
    @JdbcTypeCode(SqlTypes.JSON)
    private String configJson;

    @Column(name = "activo", nullable = false)
    private Boolean activo;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WfNodoAccion other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
