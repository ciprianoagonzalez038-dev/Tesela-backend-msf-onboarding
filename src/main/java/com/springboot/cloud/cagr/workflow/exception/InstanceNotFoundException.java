package com.springboot.cloud.cagr.workflow.exception;

/**
 * No existe una {@code pr_instancia} con el id solicitado. Distinta de
 * {@link FlowNotFoundException}, que es sobre la definicion del flujo, no
 * sobre una instancia de ejecucion concreta.
 */
public class InstanceNotFoundException extends WorkflowEngineException {

    public InstanceNotFoundException(String message) {
        super(message);
    }
}
