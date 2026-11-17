package com.springboot.cloud.cagr.workflow.exception;

/**
 * Ya existe un {@code wf_flujo} con el {@code codigo} pedido (crear o duplicar un proceso) --
 * chequeado explicitamente ANTES del insert, en vez de dejar que el {@code UNIQUE KEY
 * uq_wf_flujo_codigo} reviente con un 500 generico (mismo criterio que
 * {@code NodoOperacionInvalidaException.CODIGO_DUPLICADO} para codigos de nodo).
 */
public class FlujoCodigoDuplicadoException extends WorkflowEngineException {

    public FlujoCodigoDuplicadoException(String message) {
        super(message);
    }
}
