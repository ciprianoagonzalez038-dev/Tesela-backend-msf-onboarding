package com.springboot.cloud.cagr.workflow.web.admin;

import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.config.ConfigKeys;
import com.springboot.cloud.cagr.workflow.config.ConfigService;

/**
 * Propiedades del reporte de anomalias ({@link AdminAnomaliaController}), resueltas en vivo
 * desde {@link ConfigService} via las claves {@code ANOMALIA_*} de {@link ConfigKeys}.
 */
@Component
public class AnomaliaProperties {

    private final ConfigService configService;

    public AnomaliaProperties(ConfigService configService) {
        this.configService = configService;
    }

    /** Filas de pr_idempotencia por instancia en la ultima hora a partir de las cuales se reporta como anomalia. */
    public int getUmbralIdempotenciaUltimaHora() {
        return configService.getInt(ConfigKeys.ANOMALIA_UMBRAL_IDEMPOTENCIA_ULTIMA_HORA);
    }
}
