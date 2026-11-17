package com.springboot.cloud.cagr.workflow.web.admin.dto;

import com.fasterxml.jackson.databind.JsonNode;

/** Campo de configuracion de un {@code wf_tipo_paso}/{@code wf_tipo_accion}. Nunca expone la entidad JPA. */
public record CampoConfigDto(
        String rutaConfig,
        String etiqueta,
        String ayuda,
        String tipoDato,
        Boolean obligatorio,
        String valorPorDefecto,
        Integer orden,
        JsonNode opciones,
        JsonNode validacion) {
}
