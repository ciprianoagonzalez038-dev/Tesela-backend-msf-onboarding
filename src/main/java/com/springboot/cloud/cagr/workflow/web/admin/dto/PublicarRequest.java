package com.springboot.cloud.cagr.workflow.web.admin.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * {@code confirmar} debe ser explicitamente {@code true}: una publicacion
 * accidental cambia el flujo para todos los usuarios nuevos.
 */
public record PublicarRequest(@NotBlank(message = "El usuario es obligatorio") String usuario, boolean confirmar) {
}
