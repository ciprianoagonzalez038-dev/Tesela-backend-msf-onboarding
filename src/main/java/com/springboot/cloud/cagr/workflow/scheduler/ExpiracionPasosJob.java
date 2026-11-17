package com.springboot.cloud.cagr.workflow.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.model.LoteProcesadoResultado;

/**
 * Job 2: marca FALLIDO (error_codigo=TIMEOUT) los pasos PENDIENTE/EN_PROCESO cuyo
 * {@code expira_en} vencio (sobre todo pasos asincronos, ej. validacion de correo nunca
 * completada). Cascara delgada sobre {@link WorkflowEngine#expirarLotePasosVencidos}.
 */
@Component
public class ExpiracionPasosJob {

    private static final Logger log = LoggerFactory.getLogger(ExpiracionPasosJob.class);

    private final WorkflowEngine workflowEngine;
    private final SchedulerProperties properties;
    private final JobStatusRegistry jobStatusRegistry;

    public ExpiracionPasosJob(WorkflowEngine workflowEngine, SchedulerProperties properties, JobStatusRegistry jobStatusRegistry) {
        this.workflowEngine = workflowEngine;
        this.properties = properties;
        this.jobStatusRegistry = jobStatusRegistry;
    }

    public void ejecutar() {
        if (!properties.getExpiracionPasos().isEnabled()) {
            return;
        }
        long inicio = System.nanoTime();
        int tamLote = properties.getExpiracionPasos().getBatchSize();
        int procesadas = 0;
        int fallidas = 0;
        int lote;
        do {
            LoteProcesadoResultado resultado = workflowEngine.expirarLotePasosVencidos(tamLote);
            lote = resultado.procesadas();
            procesadas += resultado.procesadas();
            fallidas += resultado.accionesFallidas();
        } while (lote == tamLote);

        long duracionMs = (System.nanoTime() - inicio) / 1_000_000;
        log.info("ExpiracionPasosJob: {} paso(s) marcado(s) FALLIDO por TIMEOUT, {} accion(es) AL_FALLAR fallida(s), {} ms",
                procesadas, fallidas, duracionMs);
        jobStatusRegistry.registrar(JobStatusRegistry.EXPIRACION_PASOS, true, procesadas, procesadas, fallidas, duracionMs);
    }
}
