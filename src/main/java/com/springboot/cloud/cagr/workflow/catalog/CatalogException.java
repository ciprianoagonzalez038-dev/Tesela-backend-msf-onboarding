package com.springboot.cloud.cagr.workflow.catalog;

/**
 * Lanzada por {@link CatalogService#recargar()} cuando una recarga forzada del catálogo
 * falla — el catálogo previamente cargado se conserva de todas formas (ver
 * {@link CatalogService}, "conservar en fallo").
 *
 * <p>No reemplaza a {@link CatalogCodeNotFoundException}: esa sigue señalando "código no
 * encontrado" en {@code idPorCodigo}/{@code codigoPorId}/{@code itemPorId}, un problema
 * de datos, no de transporte.</p>
 */
public class CatalogException extends RuntimeException {

    public CatalogException(String message) {
        super(message);
    }

    public CatalogException(String message, Throwable cause) {
        super(message, cause);
    }
}
