package com.springboot.cloud.cagr.workflow.web.dto;

/**
 * Un error de validacion de {@code schema_salida} asociado a un campo
 * concreto del payload enviado — mismo shape que
 * {@code engine.validation.ValidationError}, pero como DTO de API
 * propio (nunca se expone un objeto del motor directamente).
 *
 * <p><b>Formato de {@code campo}, SIEMPRE consistente</b> (ver CLAUDE.md,
 * "SchemaValidationService"): nombre de propiedad sin prefijo {@code "$"}, notacion con punto
 * para anidamiento (ej. {@code "contacto.correo"}), NUNCA una ruta JsonPath cruda como
 * {@code "$.correo"}.</p>
 *
 * @param campo {@code ""} (cadena vacia) cuando el error de SCHEMA es de nivel raiz y no
 *         corresponde a ninguna propiedad concreta; {@code null} cuando el error NO es de
 *         validacion de schema en absoluto — un rechazo de negocio de un handler
 *         ({@code PasoResultado.errorCodigo}), donde el concepto de "campo" ni siquiera aplica.
 *         Distinguir ambos: {@code ""} = "es un error de campo, pero de la raiz del payload";
 *         {@code null} = "este error no es de un campo".
 */
public record ErrorCampoResponse(String campo, String codigo, String mensaje) {
}
