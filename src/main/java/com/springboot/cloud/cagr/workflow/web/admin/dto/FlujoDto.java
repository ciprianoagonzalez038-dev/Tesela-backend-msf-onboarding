package com.springboot.cloud.cagr.workflow.web.admin.dto;

/**
 * Representacion administrativa de un {@code WfFlujo}. Nunca expone {@code catalogoEstadosRootId}
 * (id crudo interno de {@code listados}, no le sirve al wizard).
 */
public record FlujoDto(String codigo, String nombre, String descripcion, Boolean activo) {
}
