package com.springboot.cloud.cagr.workflow.web.dto;

import jakarta.validation.constraints.NotBlank;

public record CrearInstanciaRequest(
        @NotBlank(message = "El codigo del flujo es obligatorio") String codigoFlujo,
        String deviceId,
        String referenciaExterna) {
}
