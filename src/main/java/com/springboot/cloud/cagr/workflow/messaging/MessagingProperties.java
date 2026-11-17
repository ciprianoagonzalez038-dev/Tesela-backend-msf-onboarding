package com.springboot.cloud.cagr.workflow.messaging;

import java.util.List;

import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.config.ConfigKeys;
import com.springboot.cloud.cagr.workflow.config.ConfigService;

/**
 * Origenes de confianza del frontend, resueltos en vivo desde {@link ConfigService} via
 * {@link ConfigKeys#MENSAJERIA_ORIGENES_PERMITIDOS}. Gobierna tanto el endpoint STOMP
 * ({@code /ws-onboarding}, ver {@code WebSocketConfig} — sigue leyendo el valor UNA SOLA VEZ
 * al registrar el endpoint, ver su Javadoc para el porqué) como el CORS de la API HTTP de
 * ejecucion (ver {@code web.WebMvcCorsConfig}, que sí se volvió genuinamente dinámico).
 */
@Component
public class MessagingProperties {

    private final ConfigService configService;

    public MessagingProperties(ConfigService configService) {
        this.configService = configService;
    }

    /** Origenes permitidos (WebSocket y CORS HTTP). */
    public List<String> getAllowedOrigins() {
        return configService.getList(ConfigKeys.MENSAJERIA_ORIGENES_PERMITIDOS);
    }
}
