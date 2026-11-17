package com.springboot.cloud.cagr.workflow.engine.model;

import java.util.List;

import com.springboot.cloud.cagr.workflow.engine.validation.ValidationError;

/**
 * Resultado de {@code WorkflowEngine.enviarPaso}/{@code avanzar}.
 *
 * @param erroresSchema poblado solo cuando {@code estado == SCHEMA_INVALIDO}; lista {@code {campo, codigo, mensaje}}
 *         lista para que el frontend la pinte junto al campo correspondiente
 */
public record PasoResultado(
        Estado estado, PasoVista pasoSiguiente, String errorCodigo, String errorMensaje, List<ValidationError> erroresSchema) {

    public enum Estado {
        AVANZA,
        SUSPENDIDO,
        FALLIDO,
        /** La salida enviada no paso la validacion contra schema_salida — ver {@link #erroresSchema}. No consume el intento del handler. */
        SCHEMA_INVALIDO,
        INSTANCIA_COMPLETADA
    }

    public static PasoResultado avanza(PasoVista siguiente) {
        return new PasoResultado(Estado.AVANZA, siguiente, null, null, null);
    }

    public static PasoResultado suspendido(PasoVista pasoActual) {
        return new PasoResultado(Estado.SUSPENDIDO, pasoActual, null, null, null);
    }

    public static PasoResultado fallido(String errorCodigo, String errorMensaje) {
        return new PasoResultado(Estado.FALLIDO, null, errorCodigo, errorMensaje, null);
    }

    public static PasoResultado schemaInvalido(List<ValidationError> errores) {
        return new PasoResultado(Estado.SCHEMA_INVALIDO, null, "SCHEMA_INVALIDO", "La salida no cumple el schema del paso", errores);
    }

    public static PasoResultado instanciaCompletada() {
        return new PasoResultado(Estado.INSTANCIA_COMPLETADA, null, null, null, null);
    }
}
