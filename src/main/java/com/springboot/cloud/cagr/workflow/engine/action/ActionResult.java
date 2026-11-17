package com.springboot.cloud.cagr.workflow.engine.action;

/**
 * Resultado de ejecutar un {@link StepActionHandler}. {@code SUSPENDER}
 * permite que un handler pida explicitamente que el motor deje la
 * instancia esperando (ademas de la suspension implicita cuando
 * {@code wf_nodo.asincrono = true}).
 *
 * @param retryAfterSegundos nullable — solo poblado cuando el fallo es por un cooldown activo
 *         (ej. {@code OtpSendHandler}), con el tiempo REAL restante. Permite que el llamador (ej.
 *         un controller de reintento) exponga un header {@code Retry-After} preciso.
 */
public record ActionResult(Status status, String errorCodigo, String errorMensaje, Integer retryAfterSegundos) {

    public enum Status {
        EXITO,
        FALLO,
        SUSPENDER
    }

    public static ActionResult exito() {
        return new ActionResult(Status.EXITO, null, null, null);
    }

    public static ActionResult fallo(String errorCodigo, String errorMensaje) {
        return new ActionResult(Status.FALLO, errorCodigo, errorMensaje, null);
    }

    public static ActionResult fallo(String errorCodigo, String errorMensaje, Integer retryAfterSegundos) {
        return new ActionResult(Status.FALLO, errorCodigo, errorMensaje, retryAfterSegundos);
    }

    public static ActionResult suspender() {
        return new ActionResult(Status.SUSPENDER, null, null, null);
    }

    public boolean esFallo() {
        return status == Status.FALLO;
    }

    public boolean esSuspender() {
        return status == Status.SUSPENDER;
    }
}
