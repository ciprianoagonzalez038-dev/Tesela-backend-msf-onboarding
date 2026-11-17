package com.springboot.cloud.cagr.workflow.web.admin.dto;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Alta de un nodo nuevo bajo {@code codigoPadre}. Siempre estructural (ver CLAUDE.md,
 * "CRUD de nodos — clasificador").
 *
 * <p>{@code tipoNodo} es un codigo del catalogo TIPOS_NODO (GRUPO/PASO/SUBFLUJO), nunca un
 * id crudo. {@code renderKey} es obligatorio (y validado contra {@code wf_tipo_paso}) solo
 * si {@code tipoNodo=PASO} -- {@code schemaSalida} y el {@code asincrono} del tipo se copian
 * automaticamente desde el catalogo, no vienen en este request (ver CLAUDE.md). {@code
 * subflujoVersionId} solo aplica si {@code tipoNodo=SUBFLUJO}.</p>
 *
 * <p>{@code estadoEntradaId}/{@code estadoResultanteId} son ids crudos (no codigos): a
 * diferencia del resto del ecosistema, el catalogo que referencian no es fijo -- lo declara
 * dinamicamente {@code wf_flujo.catalogoEstadosRootId} por flujo, y {@code CatalogService}
 * no tiene un metodo para resolver un codigo contra una raiz conocida solo por id (ver
 * CLAUDE.md, "CRUD de nodos" para el detalle). Igual que ya hace {@code WfNodo} mismo.</p>
 */
public record CrearNodoRequest(
        @NotBlank(message = "usuario es obligatorio") String usuario,
        @NotBlank(message = "codigoPadre es obligatorio") String codigoPadre,
        @NotBlank(message = "codigo es obligatorio") String codigo,
        @NotBlank(message = "tipoNodo es obligatorio") String tipoNodo,
        @NotBlank(message = "nombre es obligatorio") String nombre,
        @NotNull(message = "obligatorio es obligatorio") Boolean obligatorio,
        Boolean asincrono,
        String renderKey,
        Long estadoEntradaId,
        Long estadoResultanteId,
        Long subflujoVersionId,
        Integer timeoutSegundos,
        JsonNode configJson,
        JsonNode schemaEntrada,
        String notasCambio) {
}
