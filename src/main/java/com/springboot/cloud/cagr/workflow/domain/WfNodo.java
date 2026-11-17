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
 * Nodo del arbol jerarquico de una {@link WfFlujoVersion}. Los nodos hoja de
 * tipo PASO equivalen a una pantalla del frontend Flutter; GRUPO agrupa
 * nodos sin ejecutar nada; SUBFLUJO referencia otra {@link WfFlujoVersion}
 * completa via {@code subflujoVersion}.
 */
@Entity
@Table(name = "wf_nodo")
@Getter
@Setter
@NoArgsConstructor
public class WfNodo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "flujo_version_id", nullable = false)
    private WfFlujoVersion flujoVersion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "nodo_padre_id")
    private WfNodo nodoPadre;

    @Column(name = "codigo", length = 60, nullable = false)
    private String codigo;

    /** FK simple a {@code listados(id)}: GRUPO / PASO / SUBFLUJO. */
    @Column(name = "tipo_nodo_id", nullable = false)
    private Long tipoNodoId;

    /**
     * Columna redundante del FK compuesto contra {@code listados(id, id_root)},
     * fija en 30 (TIPOS_NODO) por CHECK de base de datos.
     */
    @Column(name = "tipo_nodo_root_id", nullable = false, insertable = true, updatable = false)
    private Long tipoNodoRootId;

    @Column(name = "nombre", length = 200, nullable = false)
    private String nombre;

    @Column(name = "orden", nullable = false)
    private Integer orden;

    /**
     * Ruta materializada, ej. {@code /contacto/celular} (concatenacion de
     * codigos de nodos ancestros). Sirve para filtrar subarboles con
     * {@code LIKE}. PROHIBIDO usarla para ordenar en profundidad: usar la
     * CTE recursiva ({@code ruta_orden}) en su lugar.
     */
    @Column(name = "ruta", length = 500, nullable = false)
    private String ruta;

    /** Profundidad del nodo en el arbol. Raiz = 0. */
    @Column(name = "nivel", nullable = false)
    private Short nivel;

    @Column(name = "obligatorio", nullable = false)
    private Boolean obligatorio;

    /** Si es {@code true}, el paso no se completa en la misma peticion; espera un evento externo. */
    @Column(name = "asincrono", nullable = false)
    private Boolean asincrono;

    /** Identificador del widget de frontend Flutter. Solo aplica a nodos de tipo PASO. */
    @Column(name = "render_key", length = 80)
    private String renderKey;

    /**
     * Estado que toma la instancia al entrar al nodo. FK simple a
     * {@code listados(id)}, SIN CHECK de root: la coherencia con el
     * catalogo declarado en {@code WfFlujo.catalogoEstadosRootId} se valida
     * en Java al publicar la version, no en base de datos.
     */
    @Column(name = "estado_entrada_id")
    private Long estadoEntradaId;

    /** Estado que toma la instancia al completar el nodo. Misma nota que {@code estadoEntradaId}. */
    @Column(name = "estado_resultante_id")
    private Long estadoResultanteId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "subflujo_version_id")
    private WfFlujoVersion subflujoVersion;

    /** Tiempo maximo del paso antes de expirar. {@code null} = sin limite. */
    @Column(name = "timeout_segundos")
    private Integer timeoutSegundos;

    /** Configuracion de UI y mapeo de entrada del paso. */
    @Column(name = "config_json", nullable = false)
    @JdbcTypeCode(SqlTypes.JSON)
    private String configJson;

    /** JSON Schema de validacion de los datos que recibe el paso. */
    @Column(name = "schema_entrada")
    @JdbcTypeCode(SqlTypes.JSON)
    private String schemaEntrada;

    /** JSON Schema de validacion de los datos que produce el paso. */
    @Column(name = "schema_salida")
    @JdbcTypeCode(SqlTypes.JSON)
    private String schemaSalida;

    /**
     * Desactivacion logica -- nunca se borra fisicamente una fila. Un nodo inactivo se trata
     * como AUSENTE del arbol logico: {@code FlowDefinitionService}/{@code FlowValidationService}
     * lo excluyen en el origen (ver {@code WfNodoRepository.findByFlujoVersionIdAndActivoTrueOrderByNivelAscOrdenAsc}),
     * y por eso ninguna regla de validacion ni el motor de ejecucion necesitan filtrarlo aparte.
     * Su {@code ruta}/{@code nivel}/{@code orden} quedan congelados en lo que eran al momento de
     * desactivarse. {@code FlowPublicationService.clonarVersion} copia este valor SIN filtrar
     * (ver CLAUDE.md) -- filtrar convertiria un soft-delete en hard-delete al clonar.
     */
    @Column(name = "activo", nullable = false)
    private Boolean activo;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WfNodo other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
