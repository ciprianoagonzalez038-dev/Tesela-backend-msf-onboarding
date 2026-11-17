package com.springboot.cloud.cagr.workflow.engine;

import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.config.ConfigKeys;
import com.springboot.cloud.cagr.workflow.config.ConfigService;

/**
 * Propiedades de {@code IdempotencyService}, resueltas en vivo desde {@link ConfigService}
 * via las claves {@code IDEMPOTENCIA_*} de {@link ConfigKeys}.
 */
@Component
public class IdempotencyProperties {

    private final ConfigService configService;

    public IdempotencyProperties(ConfigService configService) {
        this.configService = configService;
    }

    /** Horas de vigencia de una fila de {@code pr_idempotencia} desde su creacion. */
    public long getTtlHours() {
        return configService.getDuration(ConfigKeys.IDEMPOTENCIA_TTL_HORAS).toHours();
    }
}
