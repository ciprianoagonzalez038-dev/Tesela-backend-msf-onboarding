package com.springboot.cloud.cagr.workflow.web.admin.dto;

/** Respuesta compartida de {@code crear}/{@code duplicar} un proceso -- ver CLAUDE.md. */
public record FlujoVersionCreadaDto(
        String flujoCodigo,
        Long flujoVersionId,
        Integer version,
        String estadoVersion,
        String nodoRaizCodigo) {
}
