package com.springboot.cloud.cagr.workflow.engine.validation;

import java.util.List;

/** Reporte completo de {@code FlowValidationService.validarParaPublicacion}: nunca se detiene en el primer error. */
public record ValidationReport(List<ValidationIssue> issues) {

    public boolean tieneErrores() {
        return issues.stream().anyMatch(i -> i.severity() == ValidationSeverity.ERROR);
    }

    public List<ValidationIssue> errores() {
        return issues.stream().filter(i -> i.severity() == ValidationSeverity.ERROR).toList();
    }

    public List<ValidationIssue> warnings() {
        return issues.stream().filter(i -> i.severity() == ValidationSeverity.WARNING).toList();
    }
}
