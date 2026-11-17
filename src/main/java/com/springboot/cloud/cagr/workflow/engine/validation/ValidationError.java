package com.springboot.cloud.cagr.workflow.engine.validation;

/**
 * Error de validacion de un payload contra un JSON Schema, en la forma
 * que espera pintar el frontend Flutter junto al campo correspondiente.
 * NUNCA se expone el mensaje crudo de la libreria de validacion — solo
 * este triple, con codigo estable en ingles y mensaje en espanol.
 */
public record ValidationError(String campo, String codigo, String mensaje) {
}
