package com.springboot.cloud.cagr.workflow.exception;

/**
 * El {@code wf_flujo} existe pero {@code activo=false} — se rechaza la creacion de una
 * instancia nueva (ver {@code FlowDefinitionService.versionPublicada}, unico llamador:
 * {@code WorkflowEngine.crearInstancia}). Distinta de {@link FlowNotFoundException}
 * (el flujo o la version simplemente no existen) a proposito: el codigo de error debe ser
 * distinguible por el cliente, ver CLAUDE.md "wf_flujo.activo".
 */
public class FlowInactiveException extends WorkflowEngineException {

    public FlowInactiveException(String message) {
        super(message);
    }
}
