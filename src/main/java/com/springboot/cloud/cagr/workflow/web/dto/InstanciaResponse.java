package com.springboot.cloud.cagr.workflow.web.dto;

import java.time.LocalDateTime;

/**
 * Vista de API de una {@code pr_instancia}. {@code pasoActual} es
 * {@code null} cuando la instancia ya esta completada — no expone
 * {@code flujo_version_id} ni ningun otro id numerico interno.
 */
public record InstanciaResponse(String instanciaId, String estadoCodigo, LocalDateTime expiraEn, PasoResponse pasoActual) {
}
