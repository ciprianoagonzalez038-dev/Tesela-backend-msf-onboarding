package com.springboot.cloud.cagr.workflow.exception;

/**
 * {@code WorkflowEngine.reintentarPaso} fue rechazado por un cooldown o
 * limite de reenvios activo de un handler (ej. {@code OtpSendHandler}).
 *
 * <p>Se lanza (no se modela como un {@code IdempotentResult} normal) a
 * proposito: a diferencia de un rechazo de negocio determinista (ej. un
 * codigo OTP incorrecto, que para el MISMO cuerpo de peticion siempre da
 * el mismo resultado), un cooldown es dependiente del TIEMPO — el cuerpo
 * de la peticion de "reintentar" es siempre vacio, asi que cachear el
 * 429 como respuesta idempotente permanente congelaria al cliente en un
 * rechazo viejo para siempre. Lanzar hace que
 * {@code IdempotencyService.liberarTrasFallo} borre la fila guardia, asi
 * un reintento posterior (respetando {@code Retry-After}) se reevalua
 * contra el cooldown real en ese momento.
 */
public class CooldownActivoException extends WorkflowEngineException {

    private final String errorCodigo;
    private final int retryAfterSegundos;

    public CooldownActivoException(String errorCodigo, String mensaje, int retryAfterSegundos) {
        super(mensaje);
        this.errorCodigo = errorCodigo;
        this.retryAfterSegundos = retryAfterSegundos;
    }

    public String getErrorCodigo() {
        return errorCodigo;
    }

    public int getRetryAfterSegundos() {
        return retryAfterSegundos;
    }
}
