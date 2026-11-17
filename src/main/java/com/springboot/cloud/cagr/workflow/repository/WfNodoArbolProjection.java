package com.springboot.cloud.cagr.workflow.repository;

/**
 * Proyeccion de {@code WfNodoRepository.findArbolOrdenado}. La CTE recursiva
 * de {@code ./sql/consultas/arbol_flujo_version.sql} selecciona un
 * subconjunto de columnas de {@code wf_nodo} (10 de 19) mas la columna
 * calculada {@code ruta_orden}; no es seguro mapear ese resultado a la
 * entidad completa {@link com.springboot.cloud.cagr.workflow.domain.WfNodo}
 * (columnas NOT NULL como {@code config_json} quedarian ausentes). Es el
 * mecanismo idiomatico de Spring Data JPA para proyecciones de consultas
 * nativas, no un DTO de capa de aplicacion.
 */
public interface WfNodoArbolProjection {

    Long getId();

    Long getFlujoVersionId();

    Long getNodoPadreId();

    String getCodigo();

    Long getTipoNodoId();

    String getNombre();

    Integer getOrden();

    String getRuta();

    Short getNivel();

    /** Clave de ordenamiento en profundidad construida por la CTE (ver CLAUDE.md: prohibido usar {@code ruta} para esto). */
    String getRutaOrden();
}
