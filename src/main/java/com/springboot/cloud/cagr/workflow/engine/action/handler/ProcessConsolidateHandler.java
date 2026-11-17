package com.springboot.cloud.cagr.workflow.engine.action.handler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.consolidation.ConsolidationResult;
import com.springboot.cloud.cagr.workflow.consolidation.ConsolidationService;
import com.springboot.cloud.cagr.workflow.engine.action.ActionContext;
import com.springboot.cloud.cagr.workflow.engine.action.ActionResult;
import com.springboot.cloud.cagr.workflow.engine.action.StepActionHandler;

/**
 * Dispara la consolidacion ETL de la instancia terminada — orquesta, no
 * implementa: todo el trabajo (ensamblado del payload, bind tipado,
 * persistencia de {@code pr_consolidacion}) vive en
 * {@link ConsolidationService} (ver paquete {@code consolidation/}).
 *
 * <p>Un fallo de consolidacion NUNCA revierte este resultado a fallo: el
 * usuario ya completo su onboarding, y {@code ConsolidationService.consolidar}
 * ya persistio el estado {@code FALLIDA} en su propia transaccion para
 * reintento posterior via el endpoint administrativo
 * ({@code AdminConsolidationController}). Solo se deja un WARN en el log.</p>
 */
@Component
public class ProcessConsolidateHandler implements StepActionHandler {

    private static final Logger log = LoggerFactory.getLogger(ProcessConsolidateHandler.class);

    private final ConsolidationService consolidationService;

    public ProcessConsolidateHandler(ConsolidationService consolidationService) {
        this.consolidationService = consolidationService;
    }

    @Override
    public String handlerKey() {
        return "PROCESS_CONSOLIDATE";
    }

    @Override
    public ActionResult execute(ActionContext ctx) {
        ConsolidationResult resultado = consolidationService.consolidar(ctx.instanciaId());
        if (!resultado.exitosa()) {
            log.warn("PROCESS_CONSOLIDATE: la consolidacion de la instancia '{}' fallo: {}",
                    ctx.instanciaId(), resultado.errorDetalle());
        }
        return ActionResult.exito();
    }
}
