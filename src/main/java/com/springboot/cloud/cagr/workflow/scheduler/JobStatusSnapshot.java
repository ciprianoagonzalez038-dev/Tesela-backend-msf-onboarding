package com.springboot.cloud.cagr.workflow.scheduler;

import java.time.LocalDateTime;

/**
 * Foto del estado de un job en un momento dado — en memoria, sin persistencia (Paso E: "no
 * requiere persistencia"). {@code ultimaEjecucion} es {@code null} si el job nunca corrio desde
 * que arranco esta instancia del microservicio.
 */
public record JobStatusSnapshot(
        String jobId,
        LocalDateTime ultimaEjecucion,
        boolean habilitado,
        int filasEvaluadas,
        int filasProcesadas,
        int filasFallidas,
        long duracionMs) {
}
