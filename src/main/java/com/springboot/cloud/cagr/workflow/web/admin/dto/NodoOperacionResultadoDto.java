package com.springboot.cloud.cagr.workflow.web.admin.dto;

/**
 * Respuesta uniforme de toda operacion de escritura del CRUD de nodos ({@code
 * NodoAdminService}). {@code flujoVersionId} es la version REALMENTE tocada -- la original si
 * el cambio se aplico directo, o la del clon nuevo si {@code borradorCreado=true}. Ver
 * CLAUDE.md, "CRUD de nodos — clonado automatico".
 */
public record NodoOperacionResultadoDto(
        Long flujoVersionId,
        boolean borradorCreado,
        String mensaje,
        long instanciasEnCursoVersionOrigen,
        NodoDto nodo,
        ValidationReportDto validacion) {
}
