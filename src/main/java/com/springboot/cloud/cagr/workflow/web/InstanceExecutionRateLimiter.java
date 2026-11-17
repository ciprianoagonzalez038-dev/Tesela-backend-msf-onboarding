package com.springboot.cloud.cagr.workflow.web;

import java.time.Duration;

import org.springframework.stereotype.Component;

/**
 * Rate limit por {@code instanciaId} de los endpoints de ejecución (ver {@code OnboardingController}),
 * mismo mecanismo de ventana fija que {@code CallbackRateLimiter} (ver {@link FixedWindowRateLimiter}),
 * clave = {@code instanciaId} en vez de IP. Ver {@link ExecutionRateLimitProperties} para el límite
 * configurable.
 *
 * <p><b>Misma limitación en memoria, ver CLAUDE.md "BLOQUEANTES DE DESPLIEGUE"</b>: no funciona con
 * múltiples instancias del microservicio detrás del gateway — cada una lleva su propio conteo.</p>
 *
 * <p>El límite se lee de {@link ExecutionRateLimitProperties} EN CADA LLAMADA a
 * {@link #permitir}, no una sola vez en el constructor — ver el Javadoc de
 * {@link FixedWindowRateLimiter} para el porqué (necesario desde la migración a
 * {@code ConfigService}, con el beneficio adicional de que un cambio de
 * {@code RATE_LIMIT_MAX_PETICIONES_POR_MINUTO} en ms-parametrizacion se refleja sin
 * reiniciar).</p>
 */
@Component
public class InstanceExecutionRateLimiter {

    private final FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(Duration.ofMinutes(1));
    private final ExecutionRateLimitProperties properties;

    public InstanceExecutionRateLimiter(ExecutionRateLimitProperties properties) {
        this.properties = properties;
    }

    public boolean permitir(String instanciaId) {
        return limiter.permitir(instanciaId, properties.getMaxPeticionesPorMinuto());
    }

    public long segundosParaReintentar(String instanciaId) {
        return limiter.segundosRestantesVentana(instanciaId);
    }
}
