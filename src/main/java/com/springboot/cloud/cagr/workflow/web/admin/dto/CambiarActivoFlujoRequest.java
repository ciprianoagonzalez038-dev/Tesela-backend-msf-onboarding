package com.springboot.cloud.cagr.workflow.web.admin.dto;

import jakarta.validation.constraints.NotBlank;

/** Cuerpo compartido de {@code activar}/{@code desactivar} un {@code WfFlujo}. Ambos idempotentes. */
public record CambiarActivoFlujoRequest(
        @NotBlank(message = "El usuario es obligatorio") String usuario,
        String notasCambio) {
}
