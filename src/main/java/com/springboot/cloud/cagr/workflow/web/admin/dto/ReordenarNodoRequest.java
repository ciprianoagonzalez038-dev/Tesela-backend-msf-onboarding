package com.springboot.cloud.cagr.workflow.web.admin.dto;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

/**
 * Reordena los hijos ACTIVOS del nodo direccionado en la URL ({@code codigo} del path es el
 * PADRE cuyos hijos se reordenan). {@code codigosEnOrden} debe contener exactamente el
 * conjunto de codigos de los hijos activos actuales, en el orden deseado -- sin omitir ni
 * repetir ninguno (ver {@code WfNodoArbolService.reordenar}). Siempre estructural.
 */
public record ReordenarNodoRequest(
        @NotBlank(message = "usuario es obligatorio") String usuario,
        @NotEmpty(message = "codigosEnOrden no puede estar vacio") List<String> codigosEnOrden,
        String notasCambio) {
}
