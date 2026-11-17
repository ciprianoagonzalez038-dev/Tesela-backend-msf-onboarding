package com.springboot.cloud.cagr.workflow.engine.validation;

import java.util.List;

/** Resultado de validar un payload contra un JSON Schema. */
public record ValidationOutcome(boolean valido, List<ValidationError> errores) {

    public static ValidationOutcome ok() {
        return new ValidationOutcome(true, List.of());
    }

    public static ValidationOutcome invalido(List<ValidationError> errores) {
        return new ValidationOutcome(false, errores);
    }
}
