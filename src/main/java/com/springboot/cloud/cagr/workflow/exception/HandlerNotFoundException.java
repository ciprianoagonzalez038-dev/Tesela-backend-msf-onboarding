package com.springboot.cloud.cagr.workflow.exception;

/**
 * Se solicito resolver estrictamente un {@code handler_key} (via
 * {@code StepActionRegistry.resolve}, tipicamente al validar la
 * publicacion de una version) y no existe ningun
 * {@code StepActionHandler} registrado para esa clave.
 */
public class HandlerNotFoundException extends WorkflowEngineException {

    public HandlerNotFoundException(String handlerKey) {
        super("No existe un StepActionHandler registrado para la clave '" + handlerKey + "'");
    }
}
