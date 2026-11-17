package com.springboot.cloud.cagr.workflow.engine.action.handler;

import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.config.ConfigKeys;
import com.springboot.cloud.cagr.workflow.config.ConfigService;

/**
 * Propiedades de validacion de correo, resueltas en vivo desde {@link ConfigService} via las
 * claves {@code VALIDACION_*} de {@link ConfigKeys}. Usadas por {@link EmailValidationSendHandler}
 * ({@code origenPublico}) y por {@code PublicCallbackController} ({@code urlExito}/
 * {@code urlError} — a donde redirige el navegador tras procesar el callback).
 *
 * <p>{@code urlExito}/{@code urlError} pueden tener overrides por {@code cliente_id}/
 * {@code tenant} en ms-parametrizacion (ej. marca FEDEGAN) — la resolución de nivel
 * (GLOBAL/CLIENTE/TENANT/APLICACION) ocurre enteramente del lado de ms-parametrizacion, en
 * la carga inicial/refresco de {@code ConfigService}; esta clase no sabe ni le importa qué
 * nivel resolvió cada valor.</p>
 */
@Component
public class OnboardingValidationProperties {

    private final ConfigService configService;

    public OnboardingValidationProperties(ConfigService configService) {
        this.configService = configService;
    }

    /**
     * Origen (protocolo+host+puerto, SIN path) desde el que este backend es alcanzable
     * publicamente. El path del enlace de validacion NO vive aqui — se toma de
     * {@code PublicCallbackController.RUTA_VALIDACION_CORREO_ABSOLUTA}.
     */
    public String getOrigenPublico() {
        return configService.getString(ConfigKeys.VALIDACION_ORIGEN_PUBLICO);
    }

    /** A donde redirige el navegador cuando el callback de validacion procesa un token valido. */
    public String getUrlExito() {
        return configService.getString(ConfigKeys.VALIDACION_URL_EXITO);
    }

    /**
     * A donde redirige el navegador cuando el callback rechaza el token (inexistente, vencido,
     * consumido, proposito incorrecto, o rate limit) — SIEMPRE el mismo destino con un motivo
     * generico, nunca revela cual de esas condiciones fallo.
     */
    public String getUrlError() {
        return configService.getString(ConfigKeys.VALIDACION_URL_ERROR);
    }
}
