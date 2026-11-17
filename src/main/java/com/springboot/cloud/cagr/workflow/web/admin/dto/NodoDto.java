package com.springboot.cloud.cagr.workflow.web.admin.dto;

import com.fasterxml.jackson.databind.JsonNode;

/** Representacion administrativa de un {@code WfNodo}. Nunca expone la entidad JPA. */
public record NodoDto(
        String codigo,
        String codigoPadre,
        String tipoNodo,
        String nombre,
        Integer orden,
        String ruta,
        Short nivel,
        Boolean obligatorio,
        Boolean asincrono,
        String renderKey,
        Long estadoEntradaId,
        Long estadoResultanteId,
        Long subflujoVersionId,
        Integer timeoutSegundos,
        JsonNode configJson,
        JsonNode schemaEntrada,
        JsonNode schemaSalida,
        Boolean activo) {
}
