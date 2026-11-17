package com.springboot.cloud.cagr.workflow.catalog;

/**
 * Fila inmutable del catálogo compartido {@code listados}, cacheada en memoria por
 * {@link CatalogService}. No es una entidad JPA del motor: {@code listados} pertenece a
 * otro dominio (ms-lista).
 *
 * <p>Recortado a {@code id/idRoot/codigo/nombre} — {@code orden} y {@code activo} ya no
 * están disponibles porque la fuente de datos es {@code CatalogoItemDto} de
 * {@code ms-commons}, que no los expone (ver CLAUDE.md de este proyecto, "Catálogo de
 * ms-lista vía ms-commons").</p>
 */
public record ListadoItem(Long id, Long idRoot, String codigo, String nombre) {
}
