package com.springboot.cloud.cagr.workflow.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Job 3 — cumplimiento normativo (Ley 1581 de Colombia, ver CLAUDE.md "Retención de datos"):
 * purga selectiva de datos personales de instancias terminales vencidas en retencion. Cascara
 * delgada sobre {@link DataRetentionService#purgarLoteInstancias(int, int)}.
 */
@Component
public class PurgaDatosPersonalesJob {

    private static final Logger log = LoggerFactory.getLogger(PurgaDatosPersonalesJob.class);

    private final DataRetentionService dataRetentionService;
    private final SchedulerProperties properties;
    private final JobStatusRegistry jobStatusRegistry;

    public PurgaDatosPersonalesJob(
            DataRetentionService dataRetentionService, SchedulerProperties properties, JobStatusRegistry jobStatusRegistry) {
        this.dataRetentionService = dataRetentionService;
        this.properties = properties;
        this.jobStatusRegistry = jobStatusRegistry;
    }

    public void ejecutar() {
        if (!properties.getPurgaDatos().isEnabled()) {
            return;
        }
        long inicio = System.nanoTime();
        int tamLote = properties.getPurgaDatos().getBatchSize();
        int retencionDias = properties.getPurgaDatos().getRetencionDias();
        int procesadas = 0;
        int lote;
        do {
            lote = dataRetentionService.purgarLoteInstancias(tamLote, retencionDias);
            procesadas += lote;
        } while (lote == tamLote);

        long duracionMs = (System.nanoTime() - inicio) / 1_000_000;
        log.info("PurgaDatosPersonalesJob: {} instancia(s) purgada(s) (retencion {} dias), {} ms",
                procesadas, retencionDias, duracionMs);
        jobStatusRegistry.registrar(JobStatusRegistry.PURGA_DATOS_PERSONALES, true, procesadas, procesadas, 0, duracionMs);
    }
}
