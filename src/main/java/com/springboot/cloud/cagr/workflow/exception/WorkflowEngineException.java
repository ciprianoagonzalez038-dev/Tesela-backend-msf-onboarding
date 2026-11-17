package com.springboot.cloud.cagr.workflow.exception;

/**
 * Base de todas las excepciones propias del motor de workflow. Nunca se
 * lanza directamente; usar una de las subclases especificas.
 */
public class WorkflowEngineException extends RuntimeException {

    public WorkflowEngineException(String message) {
        super(message);
    }

    public WorkflowEngineException(String message, Throwable cause) {
        super(message, cause);
    }
}
