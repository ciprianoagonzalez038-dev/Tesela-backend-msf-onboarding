package com.springboot.cloud.cagr.workflow.engine.action;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.exception.HandlerNotFoundException;

/**
 * Indice en memoria de todos los {@link StepActionHandler} descubiertos
 * por Spring, por {@code handlerKey()}.
 */
@Component
public class StepActionRegistry {

    private final Map<String, StepActionHandler> handlersPorClave;
    private final NoOpActionHandler noOpActionHandler;

    public StepActionRegistry(List<StepActionHandler> handlers, NoOpActionHandler noOpActionHandler) {
        Map<String, StepActionHandler> indice = new HashMap<>();
        for (StepActionHandler handler : handlers) {
            StepActionHandler existente = indice.putIfAbsent(handler.handlerKey(), handler);
            if (existente != null) {
                throw new IllegalStateException(
                        "Handler duplicado para la clave '" + handler.handlerKey() + "': "
                                + existente.getClass().getName() + " y " + handler.getClass().getName());
            }
        }
        this.handlersPorClave = Map.copyOf(indice);
        this.noOpActionHandler = noOpActionHandler;
    }

    /** Resolucion estricta: lanza si no existe. Uso previsto: validar al publicar una version. */
    public StepActionHandler resolve(String handlerKey) {
        StepActionHandler handler = handlersPorClave.get(handlerKey);
        if (handler == null) {
            throw new HandlerNotFoundException(handlerKey);
        }
        return handler;
    }

    public boolean existe(String handlerKey) {
        return handlersPorClave.containsKey(handlerKey);
    }

    /**
     * {@code true} si el handler real resuelto para {@code handlerKey} pidio ejecutarse despues
     * del commit (ver {@link StepActionHandler#ejecutarDespuesDelCommit()}). Un {@code handlerKey}
     * sin resolver (camino de {@link NoOpActionHandler}) NUNCA difiere — un error de
     * configuracion debe fallar ruidosamente e inmediato, no quedar pospuesto hasta despues del
     * commit.
     */
    public boolean esAsincronoTrasCommit(String handlerKey) {
        StepActionHandler handler = handlersPorClave.get(handlerKey);
        return handler != null && handler.ejecutarDespuesDelCommit();
    }

    /**
     * Despacho en ejecucion: usa el handler real si existe; si no, cae en
     * {@link NoOpActionHandler} (TEMPORAL, ver su Javadoc) en vez de fallar.
     */
    public ActionResult dispatch(String handlerKey, ActionContext ctx) {
        StepActionHandler handler = handlersPorClave.get(handlerKey);
        if (handler != null) {
            return handler.execute(ctx);
        }
        return noOpActionHandler.execute(handlerKey, ctx);
    }
}
