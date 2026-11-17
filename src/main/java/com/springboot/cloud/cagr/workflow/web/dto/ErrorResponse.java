package com.springboot.cloud.cagr.workflow.web.dto;

import java.util.List;

/**
 * Cuerpo de error uniforme de las rutas de ejecucion
 * ({@code OnboardingController}). Mismo shape que
 * {@code web.admin.dto.ErrorResponse} (contrato ya establecido para las
 * rutas administrativas) pero es una clase propia: paquetes de API
 * distintos no deben compartir DTOs, cada uno evoluciona con su propio
 * controller.
 */
public record ErrorResponse(String codigo, String mensaje, List<String> detalles) {
}
