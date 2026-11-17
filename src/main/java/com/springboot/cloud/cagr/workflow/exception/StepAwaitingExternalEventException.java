package com.springboot.cloud.cagr.workflow.exception;

/**
 * {@code WorkflowEngine.enviarPaso} fue rechazado porque el nodo destino es asincrono
 * ({@code wf_nodo.asincrono = true}) y su {@code pr_nodo_instancia} vigente ya esta
 * {@code EN_PROCESO} — ya fue enviado una vez y esta esperando su evento externo (link de correo,
 * webhook). Reenviarlo no tiene sentido: la salida del paso no depende de un nuevo envio del
 * usuario, depende del evento.
 *
 * <p>Codigo distinguible ({@code PASO_EN_ESPERA_DE_EVENTO_EXTERNO}), no el generico
 * {@code INVALID_STEP} de {@link InvalidStepException} — mismo patron que
 * {@link CooldownActivoException}: una excepcion propia con su propio codigo, en vez de forzar el
 * codigo generico a llevar informacion que no tiene forma de expresar.</p>
 */
public class StepAwaitingExternalEventException extends WorkflowEngineException {

    private static final String CODIGO = "PASO_EN_ESPERA_DE_EVENTO_EXTERNO";

    public StepAwaitingExternalEventException(String mensaje) {
        super(mensaje);
    }

    public String getErrorCodigo() {
        return CODIGO;
    }
}
