package com.springboot.cloud.cagr.workflow.engine.action;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Red de seguridad para cualquier {@code handler_key} configurado en
 * {@code wf_nodo_accion} que {@link StepActionRegistry} no logra
 * resolver a una implementacion real de {@link StepActionHandler}. Ya
 * NO es un facilitador de desarrollo: las 7 implementaciones reales del
 * flujo ONBOARDING v1 existen (ver CLAUDE.md, "Handlers implementados"),
 * asi que llegar aqui en {@code dispatch} significa un error de
 * configuracion — un {@code handler_key} mal escrito, o una accion
 * activa que la regla R16 de {@code FlowValidationService} no llego a
 * revisar (ej. porque la version nunca paso por publicacion). Registra
 * un ERROR y devuelve fallo en vez de exito silencioso: antes ocultaba
 * el problema para poder probar el flujo de punta a punta sin handlers;
 * ahora ocultarlo seria peor que dejarlo fallar ruidosamente.
 *
 * <p>Sigue sin eliminarse: es la unica red contra un
 * {@code NullPointerException} (o un fallo silencioso peor) si algun
 * {@code handler_key} inconsistente llega a {@code dispatch} pese a
 * R16. Se retira cuando {@code StepActionRegistry.dispatch} deje de
 * necesitar un fallback — es decir, cuando se decida que un
 * {@code handler_key} sin resolver debe lanzar directamente en vez de
 * pasar por aqui.</p>
 *
 * <p>No implementa {@link StepActionHandler} a proposito: esa interfaz no
 * recibe la clave solicitada (cada handler real ya la conoce via su
 * propio {@code handlerKey()}), pero este fallback necesita saberla para
 * loguearla — de ahi la firma distinta.</p>
 */
@Component
public class NoOpActionHandler {

    private static final Logger log = LoggerFactory.getLogger(NoOpActionHandler.class);

    public ActionResult execute(String handlerKey, ActionContext ctx) {
        log.error(
                "handler_key '{}' no tiene ninguna implementacion real de StepActionHandler registrada — "
                        + "error de configuracion (nodoInstanciaId={}, instanciaId={})",
                handlerKey, ctx.nodoInstanciaId(), ctx.instanciaId());
        return ActionResult.fallo(
                "HANDLER_NO_IMPLEMENTADO",
                "El handler_key '" + handlerKey + "' no tiene ninguna implementacion registrada");
    }
}
