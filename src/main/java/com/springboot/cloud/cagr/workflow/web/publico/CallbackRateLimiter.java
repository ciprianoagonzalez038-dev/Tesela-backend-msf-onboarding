package com.springboot.cloud.cagr.workflow.web.publico;

import java.time.Duration;

import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.web.FixedWindowRateLimiter;

/**
 * Rate limiting BÁSICO por IP para {@code PublicCallbackController}
 * (endpoint anónimo — un token de un solo uso no evita abuso por
 * fuerza bruta/DoS de todos modos). Ventana fija simple: máximo
 * {@value #MAX_INTENTOS} intentos por IP cada {@link #VENTANA}, delegado
 * en {@link FixedWindowRateLimiter} (mecanismo compartido con
 * {@code web.InstanceExecutionRateLimiter}, ver su Javadoc).
 *
 * <p><b>Limitación conocida, igual que el broker STOMP en memoria (ver
 * CLAUDE.md, "BLOQUEANTES DE DESPLIEGUE"):</b> el conteo vive en un mapa
 * en memoria de ESTA instancia del microservicio. Con múltiples
 * instancias detrás del gateway, cada una lleva su propio conteo — un
 * atacante distribuido entre instancias no se ve limitado de forma
 * efectiva. Requiere un almacén compartido (ej. Redis) antes de escalar
 * horizontalmente. Tampoco expira entradas viejas del mapa (sin
 * eviction): aceptable para el volumen esperado de este endpoint, pero
 * un uso sostenido de IPs distintas crecería el mapa sin límite — no es
 * un problema para esta iteración, se señala para no sorprender después.</p>
 */
@Component
public class CallbackRateLimiter {

    private static final int MAX_INTENTOS = 10;
    private static final Duration VENTANA = Duration.ofMinutes(1);

    private final FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(VENTANA);

    /** {@code true} si la IP todavia esta dentro del limite para la ventana actual. */
    public boolean permitir(String ip) {
        return limiter.permitir(ip, MAX_INTENTOS);
    }
}
