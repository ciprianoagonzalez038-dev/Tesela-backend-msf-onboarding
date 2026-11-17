package com.springboot.cloud.cagr.workflow.engine.validation;

/**
 * Un hallazgo de {@code FlowValidationService.validarParaPublicacion}.
 *
 * @param severity ERROR bloquea la publicacion, WARNING no
 * @param regla identificador de la regla (ej. "R14"), ver CLAUDE.md "Validacion y publicacion"
 * @param mensaje descripcion en espanol del hallazgo
 * @param contexto referencia al elemento afectado (ej. codigo de un wf_nodo), para ubicarlo rapido
 */
public record ValidationIssue(ValidationSeverity severity, String regla, String mensaje, String contexto) {
}
