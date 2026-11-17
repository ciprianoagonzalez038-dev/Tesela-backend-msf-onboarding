package com.springboot.cloud.cagr.workflow.scheduler;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import com.springboot.cloud.cagr.workflow.config.ConfigKeys;
import com.springboot.cloud.cagr.workflow.config.ConfigService;

/**
 * Registra los 4 jobs de mantenimiento con un {@link ConfigServiceCronTrigger} cada uno, en
 * vez de {@code @Scheduled(cron = "${...}")} — ver el Javadoc de {@link ConfigServiceCronTrigger}
 * para el porqué. Los crons por defecto acá son EXACTAMENTE los que tenían las 4 clases
 * {@code Job}/{@code Purga} de {@code SchedulerProperties} antes de la migración — el
 * fallback si ms-parametrizacion no responde en el momento de calcular la próxima ejecución.
 */
@Configuration
public class SchedulingConfig implements SchedulingConfigurer {

    private final ConfigService configService;
    private final ExpiracionInstanciasJob expiracionInstanciasJob;
    private final ExpiracionPasosJob expiracionPasosJob;
    private final PurgaDatosPersonalesJob purgaDatosPersonalesJob;
    private final LimpiezaIdempotenciaJob limpiezaIdempotenciaJob;

    public SchedulingConfig(
            ConfigService configService,
            ExpiracionInstanciasJob expiracionInstanciasJob,
            ExpiracionPasosJob expiracionPasosJob,
            PurgaDatosPersonalesJob purgaDatosPersonalesJob,
            LimpiezaIdempotenciaJob limpiezaIdempotenciaJob) {
        this.configService = configService;
        this.expiracionInstanciasJob = expiracionInstanciasJob;
        this.expiracionPasosJob = expiracionPasosJob;
        this.purgaDatosPersonalesJob = purgaDatosPersonalesJob;
        this.limpiezaIdempotenciaJob = limpiezaIdempotenciaJob;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
        taskRegistrar.addTriggerTask(expiracionInstanciasJob::ejecutar,
                new ConfigServiceCronTrigger(configService,
                        ConfigKeys.JOB_EXPIRACION_INSTANCIAS_CRON, "0 */15 * * * *"));
        taskRegistrar.addTriggerTask(expiracionPasosJob::ejecutar,
                new ConfigServiceCronTrigger(configService,
                        ConfigKeys.JOB_EXPIRACION_PASOS_CRON, "0 */5 * * * *"));
        taskRegistrar.addTriggerTask(purgaDatosPersonalesJob::ejecutar,
                new ConfigServiceCronTrigger(configService,
                        ConfigKeys.JOB_PURGA_DATOS_CRON, "0 0 3 * * *"));
        taskRegistrar.addTriggerTask(limpiezaIdempotenciaJob::ejecutar,
                new ConfigServiceCronTrigger(configService,
                        ConfigKeys.JOB_LIMPIEZA_IDEMPOTENCIA_CRON, "0 0 4 * * *"));
    }
}
