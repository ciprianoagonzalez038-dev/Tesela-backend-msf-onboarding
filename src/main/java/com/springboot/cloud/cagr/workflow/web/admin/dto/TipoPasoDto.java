package com.springboot.cloud.cagr.workflow.web.admin.dto;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Tipo de pantalla (render_key) del catalogo de metadatos. {@code estado} es la unica marca de
 * disponibilidad — un tipo {@code EN_DESARROLLO} sin campos y uno {@code DISPONIBLE} sin campos
 * (ninguno hoy, pero posible) se distinguen por este campo, nunca por si {@code campos} viene
 * vacio.
 *
 * <p>{@code schemaSalida} es el JSON Schema crudo, de solo lectura — la API no deriva ninguna
 * descripcion legible de el (ver CLAUDE.md, "Sin traductor de schema en la API"): es
 * responsabilidad del frontend decidir como presentarlo. {@code null} cuando
 * {@code schemaConfigurable=true} (hoy solo {@code dynamic_form}).</p>
 */
public record TipoPasoDto(
        String renderKey,
        String nombreHumano,
        String descripcion,
        String icono,
        String estado,
        Boolean asincrono,
        Integer orden,
        List<CampoConfigDto> campos,
        JsonNode schemaSalida,
        Boolean schemaConfigurable) {
}
