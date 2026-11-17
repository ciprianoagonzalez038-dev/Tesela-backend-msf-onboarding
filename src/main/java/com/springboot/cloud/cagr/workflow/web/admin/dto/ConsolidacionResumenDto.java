package com.springboot.cloud.cagr.workflow.web.admin.dto;

import java.time.LocalDateTime;

/** Resumen de una fila de {@code pr_consolidacion}, usado por listado y por el resultado del reintento. */
public record ConsolidacionResumenDto(
        String instanciaId,
        String estadoCodigo,
        int intentos,
        String errorDetalle,
        LocalDateTime ejecutadoEn) {
}
