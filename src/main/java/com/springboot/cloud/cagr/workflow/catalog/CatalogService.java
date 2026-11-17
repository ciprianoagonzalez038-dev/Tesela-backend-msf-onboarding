package com.springboot.cloud.cagr.workflow.catalog;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Resuelve códigos del catálogo compartido {@code listados} (ms-lista) a ids y
 * viceversa, sin que el resto del motor tenga que conocer IDs numéricos ni el mecanismo
 * de transporte. PROHIBIDO escribir IDs numéricos literales en el código Java: siempre
 * resolver vía este servicio.
 *
 * <p>Este catálogo se usa para DECIDIR (resolver un estado antes de persistirlo), no
 * para presentar — por eso la implementación de producción precarga el catálogo
 * completo con health check, en vez de cache-aside con fallback degradado (ver
 * {@code ms-commons/CLAUDE.md}, "Catálogo compartido — dos estrategias").</p>
 */
public interface CatalogService {

    /** Id de la fila raíz (idRoot es nulo) por su propio código. */
    Long idRaiz(String codigoRaiz);

    /** Id de un item hijo de la raíz {@code codigoRaiz}, identificado por su propio código. */
    Long idPorCodigo(String codigoRaiz, String codigoItem);

    /** Código de cualquier fila del catálogo (raíz o item) por su id. */
    String codigoPorId(Long id);

    /** Fila completa del catálogo (raíz o item) por su id, incluido {@code idRoot}. */
    ListadoItem itemPorId(Long id);

    /** Items hijos de una raíz. */
    List<ListadoItem> itemsDeRaiz(String codigoRaiz);

    /** {@code true} si el catálogo tiene al menos una carga exitosa. */
    boolean estaCargado();

    /** Momento de la última carga exitosa, o {@code null} si nunca cargó. */
    LocalDateTime ultimaCargaExitosa();

    /** Cantidad de filas (raíces + items) actualmente en memoria. */
    int totalItems();

    /**
     * Fuerza una recarga inmediata.
     *
     * @throws CatalogException si la recarga falla — el catálogo previamente cargado se
     *         conserva de todas formas.
     */
    void recargar();
}
