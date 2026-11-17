package com.springboot.cloud.cagr.workflow.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Propiedades DE ARRANQUE del mecanismo de configuración remota — no pueden venir de
 * ms-parametrizacion sin crear una dependencia circular (son las que le dicen a
 * ms-onboarding CÓMO refrescar su configuración), así que se quedan en
 * {@code application.properties}.
 *
 * <p>Sin {@code baseUrl}: la URL de ms-parametrizacion la resuelve {@code ms-commons}
 * vía {@code app.parametrizacion.base-url} (default {@code http://ms-parametrizacion}) —
 * ver {@code ParametrizacionRemoteClientAutoConfiguration}.</p>
 *
 * <p>{@code @Getter @Setter}, no {@code @Data} — igual que el resto de las clases
 * {@code @ConfigurationProperties} del ecosistema, para evitar conflictos con el binding
 * de Spring Boot.</p>
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "onboarding.config-service")
public class ConfigServiceProperties {

    /** Intervalo de refresco periódico de la configuración en memoria. */
    private String ttlRefresco = "5m";

    /**
     * Palabras (case-insensitive) que, si aparecen en el nombre de un parámetro, hacen
     * que {@code GET /api/admin/config} enmascare su valor con {@code ****} — mismo
     * criterio que {@code app.audit.access.sensitive-fields} de ms-commons, aplicado acá
     * localmente porque esto es una lista plana nombre→valor, no un JSON anidado.
     */
    private List<String> sensitiveKeywords = List.of("password", "secret", "token", "clave", "credential");
}
