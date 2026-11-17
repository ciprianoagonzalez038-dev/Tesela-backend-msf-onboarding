package com.springboot.cloud.cagr.workflow.web.admin.dto;

import com.fasterxml.jackson.databind.JsonNode;

/** Representacion administrativa de una {@code WfNodoAccion}. Nunca expone la entidad JPA. */
public record AccionDto(
        Long id,
        String nodoCodigo,
        String momento,
        String handlerKey,
        Integer orden,
        Boolean bloqueante,
        JsonNode configJson,
        Boolean activo) {
}
