package com.springboot.cloud.cagr.workflow.config;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Reporta DOWN mientras {@link ConfigService} no tenga ninguna carga exitosa desde
 * ms-parametrizacion, UP en cuanto la tenga.
 *
 * <p>Spring Boot expone este bean en {@code /actuator/health} bajo el componente
 * {@code configService} (quita el sufijo {@code HealthIndicator} del nombre del bean —
 * convención estándar). Junto con {@code eureka.client.healthcheck.enabled=true}, este es
 * el mecanismo real que saca a ms-onboarding de rotación mientras no pueda resolver su
 * propia configuración de negocio — sin esa property, Eureka reportaría UP igual mientras
 * el proceso esté vivo, sin importar lo que diga este indicator.</p>
 */
@Component
public class ConfigServiceHealthIndicator implements HealthIndicator {

    private final ConfigService configService;

    public ConfigServiceHealthIndicator(ConfigService configService) {
        this.configService = configService;
    }

    @Override
    public Health health() {
        if (!configService.estaCargado()) {
            return Health.down()
                    .withDetail("cargado", false)
                    .build();
        }
        return Health.up()
                .withDetail("cargado", true)
                .withDetail("ultimaCargaExitosa", configService.ultimaCargaExitosa())
                .withDetail("totalParametros", configService.totalParametros())
                .build();
    }
}
