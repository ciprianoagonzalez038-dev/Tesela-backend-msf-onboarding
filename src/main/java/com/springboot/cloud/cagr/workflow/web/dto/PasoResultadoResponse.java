package com.springboot.cloud.cagr.workflow.web.dto;

import java.util.List;

/**
 * Resultado de {@code POST .../pasos/{codigoNodo}}. {@code siguientePaso}
 * es {@code null} cuando {@code resultado == FINALIZADO} (la instancia
 * se completo) o {@code FALLIDO}/{@code VALIDACION_FALLIDA} (no avanzo).
 *
 * @param estadoInstancia el {@code estadoCodigo} vigente de la instancia tras la operacion
 */
public record PasoResultadoResponse(
        ResultadoTipo resultado, PasoResponse siguientePaso, List<ErrorCampoResponse> errores, String estadoInstancia) {

    /**
     * Traduccion del {@code PasoResultado.Estado} interno del motor
     * (AVANZA/SUSPENDIDO/FALLIDO/SCHEMA_INVALIDO/INSTANCIA_COMPLETADA) al
     * vocabulario de API — nombres distintos a proposito: el motor y el
     * contrato HTTP no tienen por que evolucionar acoplados.
     */
    public enum ResultadoTipo {
        COMPLETADO,
        SUSPENDIDO,
        FALLIDO,
        VALIDACION_FALLIDA,
        FINALIZADO
    }
}
