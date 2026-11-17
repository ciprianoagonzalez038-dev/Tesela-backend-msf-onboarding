package com.springboot.cloud.cagr.workflow.scheduler;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * Estado en memoria de los 4 jobs de mantenimiento, para el endpoint administrativo
 * {@code GET /api/admin/jobs/estado} (Paso E: "Mantén el estado en memoria; no requiere
 * persistencia"). Pre-sembrado con los 4 job-id conocidos al arrancar, con
 * {@code ultimaEjecucion = null} y {@code habilitado = false} ("aún no se sabe" — no una
 * lectura real de configuración), para que el endpoint tenga algo que reportar incluso antes
 * de la primera ejecucion real. Cada job SOLO llama a {@link #registrar} cuando efectivamente
 * corrió (lo que implica que estaba habilitado — ver {@code ExpiracionInstanciasJob} y
 * análogos), así que ese primer {@code registrar} reemplaza el placeholder con el estado real.
 *
 * <p>Deliberadamente NO consulta {@code SchedulerProperties}/{@code ConfigService} aquí: este
 * bean se construye durante el refresh del contexto, ANTES de que
 * {@code RemoteConfigServiceImpl} reciba {@code ApplicationReadyEvent} y arranque la carga
 * inicial — cualquier lectura de {@code ConfigService} en un constructor de bean singleton
 * fallaría siempre con {@code ConfigException} (cache todavía vacía). Ver CLAUDE.md,
 * "Configuración de negocio remota", para la regla general.</p>
 */
@Component
public class JobStatusRegistry {

    public static final String EXPIRACION_INSTANCIAS = "expiracion-instancias";
    public static final String EXPIRACION_PASOS = "expiracion-pasos";
    public static final String PURGA_DATOS_PERSONALES = "purga-datos-personales";
    public static final String LIMPIEZA_IDEMPOTENCIA = "limpieza-idempotencia";

    private final Map<String, JobStatusSnapshot> snapshots = new ConcurrentHashMap<>();

    public JobStatusRegistry() {
        snapshots.put(EXPIRACION_INSTANCIAS, vacio(EXPIRACION_INSTANCIAS));
        snapshots.put(EXPIRACION_PASOS, vacio(EXPIRACION_PASOS));
        snapshots.put(PURGA_DATOS_PERSONALES, vacio(PURGA_DATOS_PERSONALES));
        snapshots.put(LIMPIEZA_IDEMPOTENCIA, vacio(LIMPIEZA_IDEMPOTENCIA));
    }

    private JobStatusSnapshot vacio(String jobId) {
        return new JobStatusSnapshot(jobId, null, false, 0, 0, 0, 0);
    }

    public void registrar(
            String jobId, boolean habilitado, int filasEvaluadas, int filasProcesadas, int filasFallidas, long duracionMs) {
        snapshots.put(jobId, new JobStatusSnapshot(
                jobId, LocalDateTime.now(), habilitado, filasEvaluadas, filasProcesadas, filasFallidas, duracionMs));
    }

    public Collection<JobStatusSnapshot> todos() {
        return new LinkedHashMap<>(snapshots).values();
    }
}
