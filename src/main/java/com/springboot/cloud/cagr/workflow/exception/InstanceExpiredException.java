package com.springboot.cloud.cagr.workflow.exception;

/**
 * La instancia solicitada ya paso su {@code expira_en} y no esta completada.
 */
public class InstanceExpiredException extends WorkflowEngineException {

    public InstanceExpiredException(String message) {
        super(message);
    }
}
