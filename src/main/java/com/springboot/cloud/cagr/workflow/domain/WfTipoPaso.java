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
 * Catalogo de tipos de pantalla (render_key) disponibles para el wizard de
 * configuracion de flujos en app_admin_web. Ver {@code FlowValidationService}
 * (reglas R22/R23) para como este catalogo pasa de ser decorativo a
 * autoridad verificada al publicar una {@link WfFlujoVersion}.
 */
@Entity
@Table(name = "wf_tipo_paso")
@Getter
@Setter
@NoArgsConstructor
public class WfTipoPaso {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "render_key", length = 80, nullable = false)
    private String renderKey;

    @Column(name = "nombre_humano", length = 150, nullable = false)
    private String nombreHumano;

    @Column(name = "descripcion", length = 500, nullable = false)
    private String descripcion;

    @Column(name = "icono", length = 60)
    private String icono;

    /** FK compuesta a {@code listados(id, id_root)}, root=ESTADOS_DISPONIBILIDAD. */
    @Column(name = "estado_id", nullable = false)
    private Long estadoId;

    @Column(name = "estado_root_id", nullable = false, insertable = true, updatable = false)
    private Long estadoRootId;

    /**
     * Metadata declarativa: si este TIPO es inherentemente asincrono. El motor sigue
     * consultando UNICAMENTE {@code WfNodo.asincrono} — esta columna nunca se lee en
     * ejecucion. {@code FlowValidationService} (regla R23) exige que ambos coincidan.
     */
    @Column(name = "asincrono", nullable = false)
    private Boolean asincrono;

    /**
     * JSON Schema que este tipo de pantalla produce — el contrato tecnico con el widget Flutter,
     * no una decision de negocio. Copiado por el sistema a {@code WfNodo.schemaSalida} al crear
     * un nodo; nunca editado por un funcional. {@code null} solo si {@code schemaConfigurable}.
     */
    @Column(name = "schema_salida_json")
    @JdbcTypeCode(SqlTypes.JSON)
    private String schemaSalidaJson;

    /**
     * {@code false} (default): el schema lo define este tipo, fijo para todo nodo que lo use.
     * {@code true}: el nodo define su propio schema por instancia de configuracion — reservado
     * para {@code dynamic_form}, sin implementar todavia.
     */
    @Column(name = "schema_configurable", nullable = false)
    private Boolean schemaConfigurable;

    /**
     * CODIGO (no id) del estado que toma la instancia al ENTRAR a un nodo de este tipo --
     * distinto de {@link #estadoId} de esta misma clase, que SI es un id con FK a {@code
     * listados}. Se resuelve contra el catalogo de estados del FLUJO consumidor (distinto por
     * cada flujo), nunca contra una fila fija -- ver {@code CLAUDE.md}, "estados movidos al
     * catalogo de tipos". {@code null} es un valor VALIDO: este tipo no cambia el estado de la
     * instancia al entrar (ej. {@code contact_form}, {@code biometric_consent}, {@code welcome}).
     */
    @Column(name = "estado_entrada_codigo", length = 50)
    private String estadoEntradaCodigo;

    /**
     * CODIGO (no id) del estado que toma la instancia al COMPLETAR un nodo de este tipo --
     * misma resolucion por flujo consumidor que {@link #estadoEntradaCodigo}. {@code null} es en
     * principio valido (un tipo que no produce transicion de estado), aunque hoy los 5 tipos
     * {@code DISPONIBLE} reales siempre lo declaran.
     */
    @Column(name = "estado_resultante_codigo", length = 50)
    private String estadoResultanteCodigo;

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
        if (!(o instanceof WfTipoPaso other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
