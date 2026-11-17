package com.springboot.cloud.cagr.workflow.web.admin.dto;

import java.util.List;

/** Accion automatica (handler_key) del catalogo de metadatos, espejo de {@link TipoPasoDto}. */
public record TipoAccionDto(
        String handlerKey,
        String nombreHumano,
        String descripcion,
        String estado,
        List<String> momentosPermitidos,
        Integer orden,
        List<CampoConfigDto> campos) {
}
