package com.springboot.cloud.cagr.workflow.messaging;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.PatternMatchUtils;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Valida el header {@code Origin} de cada intento de conexión WebSocket contra
 * {@link MessagingProperties#getAllowedOrigins()} — leído EN CADA HANDSHAKE, no una sola vez al
 * registrar el endpoint.
 *
 * <p><b>Por qué existe esta clase y no un simple {@code .setAllowedOrigins(...)} en
 * {@code registerStompEndpoints}</b>: {@code registerStompEndpoints} corre durante el refresh
 * del {@code ApplicationContext} — ANTES de {@code ApplicationReadyEvent}, momento en el que
 * {@code RemoteConfigServiceImpl} ni siquiera empezó a cargar la configuración desde
 * ms-parametrizacion. Cualquier lectura de {@code ConfigService} ahí falla siempre con
 * {@code ConfigException} ("cache vacía"), sin excepción — no es una carrera esporádica, es
 * arquitectónicamente imposible que sea de otra forma. Un {@link HandshakeInterceptor}, en
 * cambio, se invoca en cada intento de conexión real, mucho después de que el proceso terminó
 * de arrancar — ahí {@code MessagingProperties.getAllowedOrigins()} ya es seguro de leer.</p>
 *
 * <p>El endpoint se registra con {@code setAllowedOriginPatterns("*")} (abre la verificación
 * propia de Spring) y delega el control real a este interceptor — mismo resultado final que
 * antes (solo orígenes de la lista configurada pueden conectar), pero evaluado en el momento
 * correcto del ciclo de vida.</p>
 */
@Component
public class DynamicOriginHandshakeInterceptor implements HandshakeInterceptor {

    private final MessagingProperties messagingProperties;

    public DynamicOriginHandshakeInterceptor(MessagingProperties messagingProperties) {
        this.messagingProperties = messagingProperties;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler wsHandler, Map<String, Object> attributes) {
        String origin = request.getHeaders().getOrigin();
        if (origin == null) {
            return true;
        }

        List<String> allowedOrigins = messagingProperties.getAllowedOrigins();
        boolean permitido = allowedOrigins.stream()
                .anyMatch(pattern -> PatternMatchUtils.simpleMatch(pattern, origin));
        if (!permitido) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
        }
        return permitido;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler wsHandler, Exception exception) {
        // Nada que hacer despues del handshake.
    }
}
