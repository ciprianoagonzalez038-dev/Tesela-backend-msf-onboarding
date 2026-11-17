package com.springboot.cloud.cagr.workflow.engine.model;

import com.springboot.cloud.cagr.workflow.engine.validation.ValidationReport;

/**
 * Resultado de {@code FlowPublicationService.publicar}. Un rechazo de
 * negocio (estado invalido, validacion fallida) NO es una excepcion: es
 * un resultado esperado que el llamador (el controller administrativo)
 * traduce a 200/409/422 segun corresponda.
 */
public record PublicacionResultado(
        boolean publicada,
        MotivoRechazo motivoRechazo,
        ValidationReport reporteValidacion,
        Long flujoVersionId,
        String estadoResultante) {

    public enum MotivoRechazo {
        ESTADO_INVALIDO,
        VALIDACION_FALLIDA
    }

    public static PublicacionResultado publicada(Long flujoVersionId, String estadoResultante) {
        return new PublicacionResultado(true, null, null, flujoVersionId, estadoResultante);
    }

    public static PublicacionResultado rechazadaPorEstado(Long flujoVersionId, String estadoActual) {
        return new PublicacionResultado(false, MotivoRechazo.ESTADO_INVALIDO, null, flujoVersionId, estadoActual);
    }

    public static PublicacionResultado rechazadaPorValidacion(Long flujoVersionId, ValidationReport reporte, String estadoActual) {
        return new PublicacionResultado(false, MotivoRechazo.VALIDACION_FALLIDA, reporte, flujoVersionId, estadoActual);
    }
}
