package com.springboot.cloud.cagr.workflow.exception;

/** No existe un {@code wf_tipo_paso}/{@code wf_tipo_accion} con el {@code renderKey}/{@code handlerKey} solicitado. */
public class TipoMetadatoNotFoundException extends WorkflowEngineException {

    public TipoMetadatoNotFoundException(String message) {
        super(message);
    }
}
