package com.springboot.cloud.cagr.workflow.web.admin.dto;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.validation.constraints.NotBlank;

/**
 * Edicion de un nodo existente. Puede ser cosmetica o estructural segun que campos cambien
 * respecto al estado actual (ver {@code NodoCambioClasificador} y CLAUDE.md, "CRUD de nodos
 * — clasificador"): {@code nombre} y valores de {@code configJson} en rutas declaradas por
 * {@code wf_tipo_paso_campo} son cosmeticos; todo lo demas es estructural.
 *
 * <p><b>No permite cambiar {@code codigo} ni {@code tipoNodo}</b> -- decision deliberada de
 * alcance (ver CLAUDE.md): cambiar el tipo de un nodo ya creado (GRUPO/PASO/SUBFLUJO)
 * implicaria revalidar/despoblar campos incompatibles desde cero, un caso de uso que nadie
 * pidio y que excede el alcance de este prompt. Para cambiar el tipo, desactivar y crear un
 * nodo nuevo.</p>
 */
public record ActualizarNodoRequest(
        @NotBlank(message = "usuario es obligatorio") String usuario,
        @NotBlank(message = "nombre es obligatorio") String nombre,
        Boolean obligatorio,
        Boolean asincrono,
        String renderKey,
        Long estadoEntradaId,
        Long estadoResultanteId,
        Integer timeoutSegundos,
        JsonNode configJson,
        JsonNode schemaEntrada,
        String notasCambio) {
}
