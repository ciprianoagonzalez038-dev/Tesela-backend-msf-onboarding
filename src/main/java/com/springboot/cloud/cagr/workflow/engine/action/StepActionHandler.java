package com.springboot.cloud.cagr.workflow.engine.action;

/**
 * Implementacion Java de la logica especifica de un dominio (enviar
 * correo, verificar OTP, notificar por WebSocket...) que el motor
 * despacha por {@link #handlerKey()}. El motor de workflow no conoce
 * ninguna de estas implementaciones en tiempo de compilacion: las
 * descubre como beans de Spring y las indexa en {@link StepActionRegistry}.
 */
public interface StepActionHandler {

    /** Clave unica que la referencia en {@code wf_nodo_accion.handler_key}. */
    String handlerKey();

    ActionResult execute(ActionContext ctx);

    /**
     * {@code true} si este handler debe ejecutarse DESPUES de que la transaccion actual haga
     * commit, no durante — ver CLAUDE.md, "Carrera entre WS_NOTIFY y el commit". Su
     * {@link ActionResult} se ignora para efectos de flujo (solo se loguea si es fallo): para
     * cuando se ejecuta, la transaccion ya termino, asi que no hay forma de que un fallo bloquee
     * el paso ni de que {@code wf_nodo_accion.bloqueante} tenga efecto sobre el.
     *
     * <p>Solo tiene sentido para handlers que YA son fire-and-forget — que nunca deban poder
     * hacer fallar el paso que los dispara (ver {@code WsNotifyHandler}, el unico caso hoy). Por
     * defecto {@code false}: comportamiento actual, sincrono dentro de la transaccion.</p>
     */
    default boolean ejecutarDespuesDelCommit() {
        return false;
    }
}
