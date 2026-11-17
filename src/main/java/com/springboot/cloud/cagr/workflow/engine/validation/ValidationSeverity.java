package com.springboot.cloud.cagr.workflow.engine.validation;

/** Severidad de un {@link ValidationIssue} de {@code FlowValidationService}. */
public enum ValidationSeverity {
    /** Bloquea la publicacion. */
    ERROR,
    /** No bloquea; se reporta para que el editor del flujo lo revise. */
    WARNING
}
