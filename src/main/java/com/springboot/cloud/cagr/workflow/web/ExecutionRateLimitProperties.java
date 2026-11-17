package com.springboot.cloud.cagr.workflow.web;

import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.config.ConfigKeys;
import com.springboot.cloud.cagr.workflow.config.ConfigService;

/**
 * Rate limit de los endpoints de EJECUCIÓN ({@code OnboardingController}) por
 * {@code instanciaId}, resuelto en vivo desde {@link ConfigService} via
 * {@link ConfigKeys#RATE_LIMIT_MAX_PETICIONES_POR_MINUTO}. Default generoso: suficiente para
 * uso normal del cliente (polling, reintentos manuales), imposible de alcanzar por una
 * persona — pensado para contener un cliente en loop (ver CLAUDE.md, "Reenvio de pasos
 * asincronos"), no para tráfico legítimo.
 */
@Component
public class ExecutionRateLimitProperties {

    private final ConfigService configService;

    public ExecutionRateLimitProperties(ConfigService configService) {
        this.configService = configService;
    }

    public int getMaxPeticionesPorMinuto() {
        return configService.getInt(ConfigKeys.RATE_LIMIT_MAX_PETICIONES_POR_MINUTO);
    }
}
