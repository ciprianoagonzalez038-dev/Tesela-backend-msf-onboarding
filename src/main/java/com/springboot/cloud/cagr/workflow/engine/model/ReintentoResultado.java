package com.springboot.cloud.cagr.workflow.engine.model;

/**
 * Resultado de {@code WorkflowEngine.reintentarPaso}: redespacha
 * {@code AL_ENTRAR} sobre el nodo actual (reenviar correo/SMS) SIN crear
 * una fila nueva de {@code pr_nodo_instancia} ni tocar su estado — a
 * diferencia de {@code enviarPaso}, un rechazo aqui (cooldown,
 * maxReenvios) nunca marca el nodo {@code FALLIDO}: el nodo sigue
 * {@code PENDIENTE}, el usuario simplemente no pudo reenviar todavia.
 *
 * @param retryAfterSegundos nullable — poblado cuando el rechazo es por cooldown (ver {@code ActionResult})
 * @param pasoActual el paso actual, sin cambios, para que el llamador pueda refrescar su vista
 */
public record ReintentoResultado(
        boolean exito, String errorCodigo, String errorMensaje, Integer retryAfterSegundos, PasoVista pasoActual) {

    public static ReintentoResultado exito(PasoVista pasoActual) {
        return new ReintentoResultado(true, null, null, null, pasoActual);
    }

    public static ReintentoResultado fallo(String errorCodigo, String errorMensaje, Integer retryAfterSegundos, PasoVista pasoActual) {
        return new ReintentoResultado(false, errorCodigo, errorMensaje, retryAfterSegundos, pasoActual);
    }
}
