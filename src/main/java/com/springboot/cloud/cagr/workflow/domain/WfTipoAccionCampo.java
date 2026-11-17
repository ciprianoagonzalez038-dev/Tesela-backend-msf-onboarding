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

/** Campo de configuracion que acepta un {@link WfTipoAccion}, espejo de {@link WfTipoPasoCampo}. */
@Entity
@Table(name = "wf_tipo_accion_campo")
@Getter
@Setter
@NoArgsConstructor
public class WfTipoAccionCampo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tipo_accion_id", nullable = false)
    private WfTipoAccion tipoAccion;

    /** Ruta dentro de {@code config_json} de {@code wf_nodo_accion}, notacion de punto. */
    @Column(name = "ruta_config", length = 150, nullable = false)
    private String rutaConfig;

    @Column(name = "etiqueta", length = 150, nullable = false)
    private String etiqueta;

    @Column(name = "ayuda", length = 500)
    private String ayuda;

    /** FK compuesta a {@code listados(id, id_root)}, root=TIPOS_DATO_CONFIG. */
    @Column(name = "tipo_dato_id", nullable = false)
    private Long tipoDatoId;

    @Column(name = "tipo_dato_root_id", nullable = false, insertable = true, updatable = false)
    private Long tipoDatoRootId;

    @Column(name = "obligatorio", nullable = false)
    private Boolean obligatorio;

    @Column(name = "valor_por_defecto", length = 500)
    private String valorPorDefecto;

    @Column(name = "orden", nullable = false)
    private Integer orden;

    @Column(name = "opciones_json")
    @JdbcTypeCode(SqlTypes.JSON)
    private String opcionesJson;

    @Column(name = "validacion_json")
    @JdbcTypeCode(SqlTypes.JSON)
    private String validacionJson;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WfTipoAccionCampo other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
