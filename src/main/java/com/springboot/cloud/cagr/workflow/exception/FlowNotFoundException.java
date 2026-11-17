package com.springboot.cloud.cagr.workflow.exception;

/**
 * No existe un {@code wf_flujo} con el codigo solicitado, o no tiene
 * ninguna {@code wf_flujo_version} en estado PUBLICADA.
 */
public class FlowNotFoundException extends WorkflowEngineException {

    public FlowNotFoundException(String message) {
        super(message);
    }
}
