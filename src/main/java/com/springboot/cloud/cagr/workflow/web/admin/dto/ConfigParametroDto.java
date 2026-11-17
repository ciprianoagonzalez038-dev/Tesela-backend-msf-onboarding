package com.springboot.cloud.cagr.workflow.web.admin.dto;

/**
 * Fila de {@code GET /api/admin/config}. {@code valor} viaja enmascarado
 * ({@code "****"}) si {@code nombre} contiene alguna palabra de
 * {@code onboarding.config-service.sensitive-keywords} — hoy ningún parámetro migrado
 * es sensible, pero el resguardo queda activo para el futuro.
 */
public record ConfigParametroDto(String nombre, String valor) {
}
