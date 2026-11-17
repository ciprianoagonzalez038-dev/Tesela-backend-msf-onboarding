package com.springboot.cloud.cagr.workflow.scheduler;

import java.time.Instant;

import org.springframework.scheduling.Trigger;
import org.springframework.scheduling.TriggerContext;
import org.springframework.scheduling.support.CronTrigger;

import com.springboot.cloud.cagr.workflow.config.ConfigService;

import lombok.extern.slf4j.Slf4j;

/**
 * {@link Trigger} que resuelve el cron de un job contra {@link ConfigService} en cada
 * cálculo de "próxima ejecución", en vez de una sola vez al registrar el bean — el problema
 * que tiene {@code @Scheduled(cron = "${...}")}: esa forma evalúa el placeholder UNA SOLA
 * VEZ, así que un cron cambiado en ms-parametrizacion nunca se reflejaría sin reiniciar
 * ms-onboarding. Con este {@code Trigger}, el cambio se refleja desde la SIGUIENTE ejecución
 * programada.
 *
 * <p><b>Por qué el fallback a {@code cronPorDefecto} no viola "sin defaults locales de
 * respaldo"</b> (regla que sí aplica estrictamente dentro de {@code ejecutar()} de cada
 * job, vía {@link ConfigService#getString}/{@code getInt}/etc.): acá el cálculo de "cuándo
 * es la próxima ejecución" es infraestructura de arranque del scheduler, no una decisión de
 * negocio. Si {@link #nextExecutionTime} propagara la excepción sin capturar, arriesgaría
 * corromper el registro completo del scheduler de Spring — un resultado peor que "corre una
 * vez con el cron por defecto documentado y se autocorrige en el siguiente ciclo". Cada vez
 * que esto ocurre se loguea WARN, visible.</p>
 */
@Slf4j
public class ConfigServiceCronTrigger implements Trigger {

    private final ConfigService configService;
    private final String nombreParametro;
    private final String cronPorDefecto;

    public ConfigServiceCronTrigger(ConfigService configService, String nombreParametro, String cronPorDefecto) {
        this.configService = configService;
        this.nombreParametro = nombreParametro;
        this.cronPorDefecto = cronPorDefecto;
    }

    @Override
    public Instant nextExecution(TriggerContext triggerContext) {
        String cron;
        try {
            cron = configService.getString(nombreParametro);
        } catch (RuntimeException ex) {
            log.warn("No se pudo leer '{}' de ConfigService, se usa el cron por defecto '{}'. Causa: {}",
                    nombreParametro, cronPorDefecto, ex.getMessage());
            cron = cronPorDefecto;
        }
        return new CronTrigger(cron).nextExecution(triggerContext);
    }
}
