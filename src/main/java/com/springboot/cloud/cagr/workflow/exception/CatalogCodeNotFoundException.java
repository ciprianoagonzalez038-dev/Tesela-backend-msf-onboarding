package com.springboot.cloud.cagr.workflow.exception;

/**
 * Un codigo de raiz o de item solicitado a {@code CatalogService} no existe
 * en la tabla {@code listados}, o un id solicitado no corresponde a ninguna
 * fila. Un fallo de catalogo debe ser ruidoso, nunca silencioso.
 */
public class CatalogCodeNotFoundException extends WorkflowEngineException {

    public CatalogCodeNotFoundException(String message) {
        super(message);
    }
}
