package com.springboot.cloud.cagr.workflow.web.admin.dto;

import java.util.List;

/** Cuerpo de error uniforme de {@code AdminFlowController}. */
public record ErrorResponse(String codigo, String mensaje, List<String> detalles) {
}
