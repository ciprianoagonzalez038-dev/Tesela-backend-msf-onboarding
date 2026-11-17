package com.springboot.cloud.cagr.workflow.web.admin.dto;

import jakarta.validation.constraints.NotBlank;

/** Mover un nodo a un padre nuevo. Siempre estructural (ver CLAUDE.md, "CRUD de nodos"). */
public record MoverNodoRequest(
        @NotBlank(message = "usuario es obligatorio") String usuario,
        @NotBlank(message = "nuevoCodigoPadre es obligatorio") String nuevoCodigoPadre,
        String notasCambio) {
}
