package com.springboot.cloud.cagr.workflow.web.admin.dto;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Edicion de una accion existente. Solo {@code configJson} y {@code bloqueante} son editables
 * -- {@code momento}/{@code handlerKey} NO (mismo criterio que {@code tipoNodo} en los nodos:
 * para cambiarlos, desactivar y crear una nueva). Puede ser cosmetica o estructural segun que
 * rutas de {@code configJson} cambien (ver {@code NodoCambioClasificador.esCambioAccionCosmetico}
 * y CLAUDE.md); {@code bloqueante} SIEMPRE es estructural.
 */
public record ActualizarAccionRequest(
        @NotBlank(message = "El usuario es obligatorio") String usuario,
        @NotNull(message = "bloqueante es obligatorio") Boolean bloqueante,
        JsonNode configJson,
        String notasCambio) {
}
