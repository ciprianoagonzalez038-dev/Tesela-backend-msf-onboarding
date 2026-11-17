package com.springboot.cloud.cagr.workflow.web.admin.dto;

import java.time.LocalDateTime;

/** Resumen del estado de un job de mantenimiento, ver {@code AdminJobController}. */
public record JobEstadoDto(
        String jobId,
        LocalDateTime ultimaEjecucion,
        boolean habilitado,
        int filasEvaluadas,
        int filasProcesadas,
        int filasFallidas,
        long duracionMs) {
}
