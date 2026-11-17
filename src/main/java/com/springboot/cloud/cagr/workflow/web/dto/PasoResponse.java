package com.springboot.cloud.cagr.workflow.web.dto;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Vista de API de un paso (nodo PASO). Nunca expone {@code wf_nodo.id}
 * ni ningun otro id numerico interno: el frontend trabaja por
 * {@code codigoNodo}.
 *
 * @param titulo la CLAVE de traduccion ({@code config_json.ui.tituloKey}), no un texto resuelto —
 *         este microservicio no tiene ningun servicio de resolucion i18n; el frontend la resuelve
 * @param config el {@code config_json} completo del nodo, tal cual (incluye {@code titulo} entre otras cosas)
 * @param entrada datos ya resueltos via {@code mapeo_entrada} (ver {@code WorkflowEngine.construirEntradaJson})
 */
public record PasoResponse(
        String codigoNodo,
        String renderKey,
        String titulo,
        JsonNode config,
        JsonNode entrada,
        boolean asincrono,
        PasoProgreso progreso) {
}
