package com.springboot.cloud.cagr.workflow.exception;

/**
 * {@code WorkflowEngine.enviarPaso} fue rechazado porque la fila vigente de
 * {@code pr_nodo_instancia} ya alcanzo el tope configurado de intentos
 * ({@code PASO_MAX_INTENTOS}) — defensa en profundidad ante un
 * cliente que reenvia el mismo paso sin limite (ver CLAUDE.md, "Desborde del
 * contador de intentos"). No es temporal como {@link CooldownActivoException}
 * (no tiene sentido un retry-after: el tope no se resetea por si solo), asi
 * que sigue el patron mas simple de {@link StepAwaitingExternalEventException}
 * — codigo fijo, sin datos adicionales.
 */
public class MaxIntentosExcedidoException extends WorkflowEngineException {

    private static final String CODIGO = "LIMITE_INTENTOS_EXCEDIDO";

    public MaxIntentosExcedidoException(String mensaje) {
        super(mensaje);
    }

    public String getErrorCodigo() {
        return CODIGO;
    }
}
