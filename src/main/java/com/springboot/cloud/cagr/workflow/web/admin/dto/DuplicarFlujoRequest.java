package com.springboot.cloud.cagr.workflow.web.admin.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Duplica un proceso completo en uno nuevo, con codigo propio -- distinto de
 * {@code ClonarRequest} (esa clona una VERSION del mismo flujo). Reusa el
 * {@code catalogoEstadosRootId} del flujo origen; no se pide de nuevo.
 */
public record DuplicarFlujoRequest(
        @NotBlank(message = "El usuario es obligatorio") String usuario,
        @NotBlank(message = "codigoNuevo es obligatorio") String codigoNuevo,
        @NotBlank(message = "nombreNuevo es obligatorio") String nombreNuevo,
        String descripcionNuevo,
        String notasCambio) {
}
