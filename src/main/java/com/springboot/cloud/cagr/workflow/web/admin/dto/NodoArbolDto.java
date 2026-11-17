package com.springboot.cloud.cagr.workflow.web.admin.dto;

import java.util.List;

/**
 * Nodo del arbol de administracion ({@code GET .../arbol}), anidado por {@code hijos} -- a
 * diferencia de {@link NodoDto} (plano, usado en las respuestas de escritura), esta vista
 * SIEMPRE incluye nodos inactivos (marcados via {@code activo}), nunca pasa por la cache de
 * ejecucion de {@code FlowDefinitionService} (ver CLAUDE.md, "CRUD de nodos — GET arbol").
 */
public record NodoArbolDto(
        String codigo,
        String tipoNodo,
        String nombre,
        Integer orden,
        Short nivel,
        Boolean activo,
        List<NodoArbolDto> hijos) {
}
