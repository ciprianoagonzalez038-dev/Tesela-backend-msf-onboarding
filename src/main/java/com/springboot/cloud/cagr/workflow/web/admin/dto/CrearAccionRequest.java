package com.springboot.cloud.cagr.workflow.web.admin.dto;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Asocia una accion automatica a un nodo PASO. {@code momento} y {@code handlerKey} son
 * CODIGOS (nunca ids crudos) -- {@code momento} debe estar entre los
 * {@code wf_tipo_accion.momentos_permitidos} declarados para {@code handlerKey}, y
 * {@code handlerKey} debe existir en {@code wf_tipo_accion} y estar DISPONIBLE. {@code orden} es
 * opcional -- si se omite, se asigna al final de las acciones ya configuradas para ese nodo y
 * momento. Siempre estructural (ver CLAUDE.md, "CRUD de acciones").
 */
public record CrearAccionRequest(
        @NotBlank(message = "El usuario es obligatorio") String usuario,
        @NotBlank(message = "El momento es obligatorio") String momento,
        @NotBlank(message = "handlerKey es obligatorio") String handlerKey,
        Integer orden,
        @NotNull(message = "bloqueante es obligatorio") Boolean bloqueante,
        JsonNode configJson,
        String notasCambio) {
}
