package com.springboot.cloud.cagr.workflow.web;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Rate limiting de ventana fija por clave arbitraria — mecanismo compartido, extraido de
 * {@code CallbackRateLimiter} (que lo usaba con clave = IP) para que
 * {@code InstanceExecutionRateLimiter} (clave = instanciaId) lo reutilice de verdad en vez de
 * duplicar la misma logica de {@code ConcurrentHashMap}/ventana. NO es un bean de Spring: cada
 * consumidor crea SU PROPIA instancia con sus propios limites — no hay estado compartido entre
 * `CallbackRateLimiter` e `InstanceExecutionRateLimiter`, cada uno cuenta lo suyo.
 *
 * <p><b>Misma limitacion en memoria que documenta {@code CallbackRateLimiter}</b> (ver CLAUDE.md,
 * "BLOQUEANTES DE DESPLIEGUE"): el conteo vive en el heap de ESTA instancia del microservicio, sin
 * eviction de entradas viejas.</p>
 *
 * <p>{@code maxIntentos} se recibe POR LLAMADA en {@link #permitir(String, int)}, no en el
 * constructor — {@code InstanceExecutionRateLimiter} lo lee en vivo de
 * {@code ExecutionRateLimitProperties} (que a su vez consulta {@code ConfigService}) en cada
 * invocación, así que fijarlo una sola vez en el constructor lo hubiera dejado congelado al
 * valor del arranque (y, peor, ese valor ni siquiera existe todavía en ese momento — ver
 * CLAUDE.md, "Configuración de negocio remota"). {@code ventana} sí es un valor fijo del
 * mecanismo, no de negocio, así que se queda en el constructor.</p>
 */
public class FixedWindowRateLimiter {

    private final Duration ventana;
    private final Map<String, VentanaConteo> porClave = new ConcurrentHashMap<>();

    public FixedWindowRateLimiter(Duration ventana) {
        this.ventana = ventana;
    }

    /** {@code true} si {@code clave} todavia esta dentro del limite {@code maxIntentos} para la ventana actual. */
    public boolean permitir(String clave, int maxIntentos) {
        Instant ahora = Instant.now();
        VentanaConteo ventanaConteo = porClave.compute(clave, (k, actual) -> {
            if (actual == null || Duration.between(actual.inicio(), ahora).compareTo(ventana) > 0) {
                return new VentanaConteo(ahora, new AtomicInteger(1));
            }
            actual.contador().incrementAndGet();
            return actual;
        });
        return ventanaConteo.contador().get() <= maxIntentos;
    }

    /** Segundos restantes hasta que la ventana actual de {@code clave} expire — para el header {@code Retry-After}. */
    public long segundosRestantesVentana(String clave) {
        VentanaConteo actual = porClave.get(clave);
        if (actual == null) {
            return 0;
        }
        long restante = Duration.between(Instant.now(), actual.inicio().plus(ventana)).getSeconds();
        return Math.max(restante, 1);
    }

    private record VentanaConteo(Instant inicio, AtomicInteger contador) {
    }
}
