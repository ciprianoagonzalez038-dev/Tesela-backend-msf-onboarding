package com.springboot.cloud.cagr.workflow.config;

/**
 * Lanzada por {@link ConfigService} cuando un parámetro de negocio no existe en la
 * configuración cargada desde ms-parametrizacion, o cuando su valor no convierte al tipo
 * pedido por el consumidor.
 *
 * <p>Deliberadamente NO capturada por ningún handler específico — cae al catch-all de
 * {@code GlobalExceptionHandler} (ms-commons), que responde 500 con el stack trace
 * completo logueado. Un parámetro faltante o mal tipado es un error de despliegue, no
 * una regla de negocio: no amerita un 4xx "amigable" que invite a tratarlo como un caso
 * esperado.</p>
 */
public class ConfigException extends RuntimeException {

    public ConfigException(String message) {
        super(message);
    }

    public ConfigException(String message, Throwable cause) {
        super(message, cause);
    }
}
