package com.springboot.cloud.cagr.workflow.web.admin.dto;

import jakarta.validation.constraints.NotBlank;

public record ClonarRequest(@NotBlank(message = "El usuario es obligatorio") String usuario, String notasCambio) {
}
