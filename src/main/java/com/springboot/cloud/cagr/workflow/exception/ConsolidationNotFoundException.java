package com.springboot.cloud.cagr.workflow.exception;

/**
 * No existe una fila de {@code pr_consolidacion} para el {@code instanciaId}
 * solicitado — la instancia todavia no termino su flujo (nunca se disparo
 * {@code PROCESS_CONSOLIDATE}) o el id no corresponde a ninguna instancia.
 */
public class ConsolidationNotFoundException extends WorkflowEngineException {

    public ConsolidationNotFoundException(String instanciaId) {
        super("No existe una consolidacion para la instancia '" + instanciaId + "'");
    }
}
