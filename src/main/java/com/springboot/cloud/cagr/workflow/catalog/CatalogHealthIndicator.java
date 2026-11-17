package com.springboot.cloud.cagr.workflow.catalog;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Reporta DOWN mientras {@link CatalogService} no tenga ninguna carga exitosa desde
 * ms-lista, UP en cuanto la tenga.
 *
 * <p>Spring Boot expone este bean en {@code /actuator/health} bajo el componente
 * {@code catalog} (quita el sufijo {@code HealthIndicator} del nombre del bean —
 * convención estándar). Junto con {@code eureka.client.healthcheck.enabled=true}
 * (ya activo, compartido con {@code configService}), este es el mecanismo real que saca
 * a ms-onboarding de rotación mientras no pueda resolver su propio catálogo.</p>
 */
@Component
public class CatalogHealthIndicator implements HealthIndicator {

    private final CatalogService catalogService;

    public CatalogHealthIndicator(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @Override
    public Health health() {
        if (!catalogService.estaCargado()) {
            return Health.down()
                    .withDetail("cargado", false)
                    .build();
        }
        return Health.up()
                .withDetail("cargado", true)
                .withDetail("ultimaCargaExitosa", catalogService.ultimaCargaExitosa())
                .withDetail("totalItems", catalogService.totalItems())
                .build();
    }
}
