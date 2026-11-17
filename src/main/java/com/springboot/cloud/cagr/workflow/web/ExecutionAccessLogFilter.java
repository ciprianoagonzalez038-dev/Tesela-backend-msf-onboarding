package com.springboot.cloud.cagr.workflow.web;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Traza cada petición a los endpoints de ejecución ({@code /api/v1/onboarding/**}) y al callback
 * público de validación de correo ({@code /api/v1/publico/**}) — sin autenticación (ver CLAUDE.md,
 * "BLOQUEANTES DE DESPLIEGUE"), la trazabilidad es hoy la única defensa disponible.
 *
 * <p><b>Por qué no reusar {@code CustomAuditAccessAuditable} de ms-commons</b>: ese mecanismo SÍ
 * captura {@code ipOrigen}/{@code userAgent} correctamente (verificado leyendo
 * {@code CustomAuditAccessFilter}/{@code CustomAuditAccessContext} — respeta
 * {@code X-Forwarded-For} tomando la primera IP de la cadena), pero también persiste el CUERPO
 * completo de la petición y la respuesta en {@code auditoria_peticiones_api}, sanitizado solo
 * para campos con nombres genéricos de credenciales ({@code password/clave/token/...}) — no
 * conoce {@code correo}, {@code telefono} ni el código OTP, que es justo lo que
 * {@code DATOS_CONTACTO}/{@code CODIGO_OTP} reciben. Este filtro NUNCA lee ni registra ningún
 * cuerpo — solo metadatos — precisamente para no repetir ese riesgo.</p>
 *
 * <p><b>Una sola línea INFO estructurada por petición</b>: timestamp, método, ruta, instanciaId
 * (cuando la ruta lo lleva — {@code crearInstancia} no tiene instanciaId en el REQUEST, solo en
 * la respuesta; se deja constancia con {@code "-"} en vez de leer el cuerpo de la respuesta para
 * extraerlo), IP de origen, User-Agent, código de respuesta y duración en ms. Se resuelve
 * DESPUÉS de que la cadena completa termine (igual que {@code CustomAuditAccessFilter}), para
 * conocer el código HTTP final.</p>
 *
 * <p><b>{@code X-Forwarded-For} es falsificable</b> por cualquier cliente si este servicio queda
 * expuesto directamente a Internet (sin pasar por el gateway) — la IP registrada solo es
 * confiable cuando el gateway que está delante SANEA ese header (lo sobrescribe con la conexión
 * TCP real, no lo concatena a lo que trae el cliente). Ver CLAUDE.md, "BLOQUEANTES DE
 * DESPLIEGUE".</p>
 */
@Component
public class ExecutionAccessLogFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(ExecutionAccessLogFilter.class);
    private static final Pattern INSTANCIA_ID_PATTERN = Pattern.compile("/instancias/([^/]+)");
    private static final String SIN_DATO = "-";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!aplicaARutaDeEjecucion(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        long inicio = System.currentTimeMillis();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long duracionMs = System.currentTimeMillis() - inicio;
            log.info(
                    "timestamp={} metodo={} ruta={} instanciaId={} ip={} userAgent={} codigoRespuesta={} duracionMs={}",
                    LocalDateTime.now(), request.getMethod(), request.getRequestURI(), instanciaIdDeLaRuta(request),
                    ipOrigen(request), userAgent(request), response.getStatus(), duracionMs);
        }
    }

    private boolean aplicaARutaDeEjecucion(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri.startsWith("/api/v1/onboarding/") || uri.startsWith("/api/v1/publico/");
    }

    private String instanciaIdDeLaRuta(HttpServletRequest request) {
        Matcher matcher = INSTANCIA_ID_PATTERN.matcher(request.getRequestURI());
        return matcher.find() ? matcher.group(1) : SIN_DATO;
    }

    private String ipOrigen(HttpServletRequest request) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return forwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private String userAgent(HttpServletRequest request) {
        String userAgent = request.getHeader("User-Agent");
        return userAgent != null ? userAgent : SIN_DATO;
    }
}
