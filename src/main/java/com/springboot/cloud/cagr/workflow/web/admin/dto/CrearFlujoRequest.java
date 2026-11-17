package com.springboot.cloud.cagr.workflow.web.admin.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Crea un proceso nuevo: {@code wf_flujo} + version 1 BORRADOR + nodo raiz (ver CLAUDE.md, "API
 * administrativa de flujos"). {@code catalogoEstadosCodigo} es un CODIGO del catalogo
 * {@code listados} (ej. {@code ESTADOS_ONBOARDING}), resuelto via
 * {@code CatalogService.idRaiz(codigo)} -- nunca un id crudo.
 */
public record CrearFlujoRequest(
        @NotBlank(message = "El usuario es obligatorio") String usuario,
        @NotBlank(message = "El codigo es obligatorio") String codigo,
        @NotBlank(message = "El nombre es obligatorio") String nombre,
        String descripcion,
        @NotBlank(message = "catalogoEstadosCodigo es obligatorio") String catalogoEstadosCodigo,
        String notasCambio) {
}
