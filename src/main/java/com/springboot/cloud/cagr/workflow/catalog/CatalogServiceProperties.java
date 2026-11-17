package com.springboot.cloud.cagr.workflow.catalog;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Propiedades DE ARRANQUE del refresco periódico del catálogo — no pueden venir de
 * ms-parametrizacion sin encadenar la resolución de arranque (ms-parametrizacion →
 * ms-lista → ms-onboarding en vez de dos dependencias independientes en paralelo), mismo
 * razonamiento que ya documenta {@code ConfigServiceProperties} para su propio
 * {@code ttlRefresco}. Se quedan en {@code application.properties}.
 *
 * <p>Sin {@code baseUrl}: la URL de ms-lista la resuelve {@code ms-commons} vía
 * {@code app.catalogo.listados.base-url} (default {@code http://ms-lista}).</p>
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "onboarding.catalog-service")
public class CatalogServiceProperties {

    /** Intervalo de refresco periódico del catálogo en memoria. */
    private String ttlRefresco = "5m";
}
