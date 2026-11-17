package com.springboot.cloud.cagr.workflow.config;

/**
 * Vista de un parámetro de configuración vigente — usada por {@link ConfigService#listar()}
 * y expuesta en {@code GET /api/admin/config}. Sin nivel: ms-parametrizacion resuelve por match
 * directo {@code (servicio, nombre)}, cada parámetro tiene un único valor.
 */
public record ParametroConfigView(String nombre, String valor) {
}
