package com.springboot.cloud.cagr.workflow.web.dto;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.validation.constraints.NotNull;

public record EnviarPasoRequest(@NotNull(message = "La salida del paso es obligatoria") JsonNode salida) {
}
