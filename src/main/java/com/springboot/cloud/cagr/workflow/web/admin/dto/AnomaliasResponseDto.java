package com.springboot.cloud.cagr.workflow.web.admin.dto;

import java.util.List;

/** Respuesta de {@code GET /api/admin/instancias/anomalas}, ver {@code AdminAnomaliaController}. */
public record AnomaliasResponseDto(
        List<AnomaliaNodoDto> nodosConMuchosIntentos,
        List<AnomaliaIdempotenciaDto> instanciasConMuchaIdempotencia) {
}
