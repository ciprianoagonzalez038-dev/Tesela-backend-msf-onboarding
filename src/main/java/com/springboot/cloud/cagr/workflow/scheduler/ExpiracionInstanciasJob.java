package com.springboot.cloud.cagr.workflow.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.model.LoteProcesadoResultado;

/**
 * Job 1: expira instancias con {@code expira_en} vencido y estado NO terminal. Cascara delgada
 * — todo el trabajo transaccional por lote vive en {@link WorkflowEngine#expirarLoteInstanciasVencidas}
 * (bean distinto, ver su Javadoc para el porque).
 */
@Component
public class ExpiracionInstanciasJob {

    private static final Logger log = LoggerFactory.getLogger(ExpiracionInstanciasJob.class);

    private final WorkflowEngine workflowEngine;
    private final SchedulerProperties properties;
    private final JobStatusRegistry jobStatusRegistry;

    public ExpiracionInstanciasJob(WorkflowEngine workflowEngine, SchedulerProperties properties, JobStatusRegistry jobStatusRegistry) {
        this.workflowEngine = workflowEngine;
        this.properties = properties;
        this.jobStatusRegistry = jobStatusRegistry;
    }

    public void ejecutar() {
        boolean habilitado = properties.getExpiracionInstancias().isEnabled();
        if (!habilitado) {
            return;
        }
        long inicio = System.nanoTime();
        int tamLote = properties.getExpiracionInstancias().getBatchSize();
        int procesadas = 0;
        int fallidas = 0;
        int lote;
        do {
            LoteProcesadoResultado resultado = workflowEngine.expirarLoteInstanciasVencidas(tamLote);
            lote = resultado.procesadas();
            procesadas += resultado.procesadas();
            fallidas += resultado.accionesFallidas();
        } while (lote == tamLote);

        long duracionMs = (System.nanoTime() - inicio) / 1_000_000;
        log.info("ExpiracionInstanciasJob: {} instancia(s) expirada(s), {} accion(es) AL_EXPIRAR fallida(s), {} ms",
                procesadas, fallidas, duracionMs);
        jobStatusRegistry.registrar(JobStatusRegistry.EXPIRACION_INSTANCIAS, true, procesadas, procesadas, fallidas, duracionMs);
    }
}
