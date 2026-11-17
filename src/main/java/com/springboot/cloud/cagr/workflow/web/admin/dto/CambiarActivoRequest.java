package com.springboot.cloud.cagr.workflow.web.admin.dto;

import jakarta.validation.constraints.NotBlank;

/** Cuerpo compartido de {@code desactivar}/{@code reactivar}. Ambas siempre estructurales. */
public record CambiarActivoRequest(
        @NotBlank(message = "usuario es obligatorio") String usuario,
        String notasCambio) {
}
