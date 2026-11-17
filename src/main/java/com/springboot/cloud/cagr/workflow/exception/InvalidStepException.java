package com.springboot.cloud.cagr.workflow.exception;

/**
 * Se intento operar sobre un paso que no es el paso actual de la instancia
 * (saltar o retroceder), o el flujo no tiene pasos ejecutables.
 */
public class InvalidStepException extends WorkflowEngineException {

    public InvalidStepException(String message) {
        super(message);
    }
}
