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
 * Campo de configuracion que acepta un {@link WfTipoPaso} — define el
 * formulario que el wizard genera en vez de exponer {@code config_json}
 * crudo. Ver {@code CLAUDE.md}, "Modulo de metadatos" para el alcance
 * deliberado (solo rutas {@code ui.*}/config real, no rutas estructurales).
 */
@Entity
@Table(name = "wf_tipo_paso_campo")
@Getter
@Setter
@NoArgsConstructor
public class WfTipoPasoCampo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tipo_paso_id", nullable = false)
    private WfTipoPaso tipoPaso;

    /** Ruta dentro de {@code config_json} del nodo, notacion de punto (ej. {@code ui.digitos}). */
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

    /** Lista {@code {valor,etiqueta}} cuando {@code tipoDato = SELECCION}. {@code null} en cualquier otro tipo. */
    @Column(name = "opciones_json")
    @JdbcTypeCode(SqlTypes.JSON)
    private String opcionesJson;

    /** Restricciones adicionales (min, max, patron) que el wizard aplica antes de permitir guardar. */
    @Column(name = "validacion_json")
    @JdbcTypeCode(SqlTypes.JSON)
    private String validacionJson;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WfTipoPasoCampo other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
