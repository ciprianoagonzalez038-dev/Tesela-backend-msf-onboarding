package com.springboot.cloud.cagr.workflow.exception;

/**
 * No existe ningun {@code ProcessConsolidator} registrado para el
 * {@code wf_flujo.codigo} de la instancia que se intenta consolidar.
 */
public class ConsolidatorNotFoundException extends WorkflowEngineException {

    public ConsolidatorNotFoundException(String flujoCodigo) {
        super("No existe un ProcessConsolidator registrado para el flujo '" + flujoCodigo + "'");
    }
}
