package com.springboot.cloud.cagr.workflow.web.admin.dto;

import java.util.List;

/** Un {@code WfFlujo} con todas sus versiones anidadas -- respuesta de {@code GET /api/admin/flujos}. */
public record FlujoConVersionesDto(
        String codigo,
        String nombre,
        String descripcion,
        Boolean activo,
        List<VersionResumenDto> versiones) {
}
