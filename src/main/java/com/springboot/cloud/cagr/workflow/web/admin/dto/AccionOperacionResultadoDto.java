package com.springboot.cloud.cagr.workflow.web.admin.dto;

/**
 * Respuesta uniforme de toda operacion de escritura del CRUD de acciones ({@code
 * AccionAdminService}) -- mismo contrato que {@code NodoOperacionResultadoDto} (nodos), ver
 * CLAUDE.md.
 */
public record AccionOperacionResultadoDto(
        Long flujoVersionId,
        boolean borradorCreado,
        String mensaje,
        long instanciasEnCursoVersionOrigen,
        AccionDto accion,
        ValidationReportDto validacion) {
}
