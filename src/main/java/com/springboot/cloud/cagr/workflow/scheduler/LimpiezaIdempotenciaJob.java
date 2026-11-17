package com.springboot.cloud.cagr.workflow.scheduler;

import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.repository.PrIdempotenciaRepository;

/**
 * Job 4: elimina filas de {@code pr_idempotencia} con {@code expira_en} vencido. No necesita
 * ningun companion transaccional propio ni coordinacion {@code SKIP LOCKED}: un {@code DELETE}
 * por predicado es idempotente por naturaleza (borrar una fila ya borrada es un no-op) y
 * {@code PrIdempotenciaRepository.deleteByExpiraEnBefore} ya es transaccional por si mismo (bean
 * de Spring Data, distinto de este job) — se llama directo desde el {@code @Scheduled}.
 */
@Component
public class LimpiezaIdempotenciaJob {

    private static final Logger log = LoggerFactory.getLogger(LimpiezaIdempotenciaJob.class);

    private final PrIdempotenciaRepository prIdempotenciaRepository;
    private final SchedulerProperties properties;
    private final JobStatusRegistry jobStatusRegistry;

    public LimpiezaIdempotenciaJob(
            PrIdempotenciaRepository prIdempotenciaRepository, SchedulerProperties properties, JobStatusRegistry jobStatusRegistry) {
        this.prIdempotenciaRepository = prIdempotenciaRepository;
        this.properties = properties;
        this.jobStatusRegistry = jobStatusRegistry;
    }

    public void ejecutar() {
        if (!properties.getLimpiezaIdempotencia().isEnabled()) {
            return;
        }
        long inicio = System.nanoTime();
        int borradas = prIdempotenciaRepository.deleteByExpiraEnBefore(LocalDateTime.now());
        long duracionMs = (System.nanoTime() - inicio) / 1_000_000;

        log.info("LimpiezaIdempotenciaJob: {} fila(s) de pr_idempotencia vencida(s) eliminada(s), {} ms", borradas, duracionMs);
        jobStatusRegistry.registrar(JobStatusRegistry.LIMPIEZA_IDEMPOTENCIA, true, borradas, borradas, 0, duracionMs);
    }
}
