package com.springboot.cloud.cagr.workflow.scheduler;

import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.config.ConfigKeys;
import com.springboot.cloud.cagr.workflow.config.ConfigService;

/**
 * Configuracion de los 4 jobs de mantenimiento, resuelta en vivo desde {@link ConfigService}
 * via las claves {@code JOB_*} de {@link ConfigKeys} — {@code enabled}/{@code batchSize}/
 * {@code retencionDias} se consultan en el momento de cada {@code ejecutar()}, igual que
 * antes de la migracion.
 *
 * <p>El {@code cron} de cada job YA NO se expone acá: {@code @Scheduled(cron = "${...}")} se
 * evalúa una sola vez al registrar el bean, así que un cron cambiado en ms-parametrizacion
 * nunca se habría reflejado sin reiniciar. Se resuelve con un {@link org.springframework.scheduling.Trigger}
 * dinámico ({@code ConfigServiceCronTrigger}, registrado por {@code SchedulingConfig}) que
 * consulta {@code ConfigService} en cada cálculo de "próxima ejecución" — ver esas dos clases.</p>
 *
 * <p>Los 4 jobs quedaban {@code enabled=false} en {@code application-local.properties} para
 * que correr {@code @SpringBootTest} en local no disparara crons reales contra la base
 * compartida. Esa property ya no existe — {@code enabled} es único y compartido por todos los
 * consumidores de ms-parametrizacion. El equivalente para TESTS AUTOMATIZADOS ahora es
 * {@code StaticTestConfigServiceImpl} (perfil {@code test}), no un archivo de properties.</p>
 */
@Component
public class SchedulerProperties {

    private final ConfigService configService;

    public SchedulerProperties(ConfigService configService) {
        this.configService = configService;
    }

    public Job getExpiracionInstancias() {
        return new Job(configService, ConfigKeys.JOB_EXPIRACION_INSTANCIAS_HABILITADO,
                ConfigKeys.JOB_EXPIRACION_INSTANCIAS_TAMANO_LOTE);
    }

    public Job getExpiracionPasos() {
        return new Job(configService, ConfigKeys.JOB_EXPIRACION_PASOS_HABILITADO,
                ConfigKeys.JOB_EXPIRACION_PASOS_TAMANO_LOTE);
    }

    public Purga getPurgaDatos() {
        return new Purga(configService, ConfigKeys.JOB_PURGA_DATOS_HABILITADO,
                ConfigKeys.JOB_PURGA_DATOS_TAMANO_LOTE, ConfigKeys.JOB_PURGA_DATOS_RETENCION_DIAS);
    }

    public Job getLimpiezaIdempotencia() {
        // Sin tamanoLoteKey: este job borra por predicado directo, nunca llama getBatchSize().
        return new Job(configService, ConfigKeys.JOB_LIMPIEZA_IDEMPOTENCIA_HABILITADO, null);
    }

    public static class Job {
        protected final ConfigService configService;
        protected final String habilitadoKey;
        protected final String tamanoLoteKey;

        Job(ConfigService configService, String habilitadoKey, String tamanoLoteKey) {
            this.configService = configService;
            this.habilitadoKey = habilitadoKey;
            this.tamanoLoteKey = tamanoLoteKey;
        }

        public boolean isEnabled() {
            return configService.getBoolean(habilitadoKey);
        }

        public int getBatchSize() {
            return configService.getInt(tamanoLoteKey);
        }
    }

    public static class Purga extends Job {
        private final String retencionDiasKey;

        Purga(ConfigService configService, String habilitadoKey, String tamanoLoteKey, String retencionDiasKey) {
            super(configService, habilitadoKey, tamanoLoteKey);
            this.retencionDiasKey = retencionDiasKey;
        }

        /** Dias desde la ultima actualizacion de una instancia terminal para que sea candidata a purga. */
        public int getRetencionDias() {
            return configService.getInt(retencionDiasKey);
        }
    }
}
