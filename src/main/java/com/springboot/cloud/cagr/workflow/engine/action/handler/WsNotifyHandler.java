package com.springboot.cloud.cagr.workflow.engine.action.handler;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.springboot.cloud.cagr.workflow.engine.action.ActionContext;
import com.springboot.cloud.cagr.workflow.engine.action.ActionResult;
import com.springboot.cloud.cagr.workflow.engine.action.StepActionHandler;
import com.springboot.cloud.cagr.workflow.messaging.InstanceNotificationService;

/**
 * Notifica al frontend por WebSocket que un paso avanzo, leyendo el
 * nombre del evento de {@code wf_nodo_accion.config_json.evento}. El
 * payload publicado es deliberadamente liviano y son solo CODIGOS —
 * {@code {"evento": "...", "nodo": "..."}} — nunca un id numerico interno
 * (ver CLAUDE.md, "Notificaciones en tiempo real": regla de
 * codigos-nunca-ids que rige el resto del contrato). Es solo una senal
 * para que el cliente refresque su estado (via {@code obtenerPasoActual});
 * no reemplaza al polling.
 *
 * <p>UNICO handler que captura excepciones genericas para devolver
 * exito: si la publicacion WS falla, se registra WARN y el flujo sigue.
 * Es una excepcion deliberada a la regla general de no capturar para
 * "salvar" un fallo — perder una notificacion en tiempo real no es grave
 * porque el cliente tiene polling de respaldo (ver
 * {@code com.springboot.cloud.cagr.workflow.messaging.WebSocketConfig}).
 * Esa misma naturaleza fire-and-forget es lo que permite que este sea el
 * unico handler con {@link #ejecutarDespuesDelCommit()} en {@code true}
 * — ver CLAUDE.md, "Carrera entre WS_NOTIFY y el commit".</p>
 */
@Component
public class WsNotifyHandler implements StepActionHandler {

    private static final Logger log = LoggerFactory.getLogger(WsNotifyHandler.class);

    private final InstanceNotificationService instanceNotificationService;

    public WsNotifyHandler(InstanceNotificationService instanceNotificationService) {
        this.instanceNotificationService = instanceNotificationService;
    }

    @Override
    public String handlerKey() {
        return "WS_NOTIFY";
    }

    @Override
    public boolean ejecutarDespuesDelCommit() {
        return true;
    }

    @Override
    public ActionResult execute(ActionContext ctx) {
        JsonNode configAccion = ctx.configAccion();
        String evento = configAccion != null ? configAccion.path("evento").asText("PASO_COMPLETADO") : "PASO_COMPLETADO";

        try {
            Map<String, Object> payload = Map.of(
                    "evento", evento,
                    "nodo", ctx.nodo().getCodigo());
            instanceNotificationService.notificar(ctx.instanciaId(), evento, payload);
        } catch (RuntimeException e) {
            log.warn(
                    "No se pudo publicar la notificacion WS (evento='{}', instancia='{}'); el cliente sigue teniendo "
                            + "polling de respaldo",
                    evento, ctx.instanciaId(), e);
        }

        return ActionResult.exito();
    }
}
