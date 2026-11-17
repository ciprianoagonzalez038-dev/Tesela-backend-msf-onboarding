package com.springboot.cloud.cagr.workflow.web.admin.dto;

/** Instancia con volumen anomalo de filas de pr_idempotencia en la ultima hora, ver {@code AdminAnomaliaController}. */
public record AnomaliaIdempotenciaDto(String instanciaId, long totalUltimaHora) {
}
