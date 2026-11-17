package com.springboot.cloud.cagr.workflow.engine.model;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Resultado de {@code IdempotencyService.ejecutar(...)}.
 *
 * <p>Solo {@code EJECUTADA} lleva un {@code resultado} fuertemente
 * tipado (el valor real que devolvio el {@code Supplier}): para los
 * otros tres estados, el resultado original no esta disponible como
 * objeto Java — {@code pr_idempotencia} solo persiste su representacion
 * JSON cruda ({@code respuesta_json}), sin el tipo concreto (borrado de
 * tipos), asi que se expone tal cual (verbatim, sin re-deserializar) en
 * {@code respuestaAlmacenada}. {@code estadoHttp} en cambio SIEMPRE se
 * conoce (via {@code IdempotentResult}) y siempre viene poblado, para
 * que el controller lea un solo campo sin importar la rama.</p>
 *
 * @param estado que camino tomo la llamada
 * @param resultado valor real del {@code Supplier}; solo poblado si {@code estado == EJECUTADA}
 * @param respuestaAlmacenada {@code pr_idempotencia.respuesta_json} de una llamada previa; poblado solo en {@code REPETIDA}
 * @param estadoHttp el codigo HTTP a responder — de la ejecucion real ({@code EJECUTADA}) o de {@code pr_idempotencia.estado_http} ({@code REPETIDA})
 */
public record IdempotencyOutcome<T>(
        Estado estado,
        T resultado,
        JsonNode respuestaAlmacenada,
        Integer estadoHttp) {

    public enum Estado {
        /** Primera vez que se ve esta clave: la operacion se ejecuto de verdad. */
        EJECUTADA,
        /** Clave ya completada antes, con la misma huella: se devuelve la respuesta almacenada sin reejecutar. */
        REPETIDA,
        /** Clave con una peticion en curso (aun no completada): el llamador debe rechazar, no ejecutar en paralelo. */
        EN_PROCESO,
        /** Misma clave, cuerpo de peticion distinto: error del cliente. */
        CONFLICTO_HUELLA
    }

    public static <T> IdempotencyOutcome<T> ejecutada(T resultado, Integer estadoHttp) {
        return new IdempotencyOutcome<>(Estado.EJECUTADA, resultado, null, estadoHttp);
    }

    public static <T> IdempotencyOutcome<T> repetida(JsonNode respuestaAlmacenada, Integer estadoHttp) {
        return new IdempotencyOutcome<>(Estado.REPETIDA, null, respuestaAlmacenada, estadoHttp);
    }

    public static <T> IdempotencyOutcome<T> enProceso() {
        return new IdempotencyOutcome<>(Estado.EN_PROCESO, null, null, null);
    }

    public static <T> IdempotencyOutcome<T> conflictoHuella() {
        return new IdempotencyOutcome<>(Estado.CONFLICTO_HUELLA, null, null, null);
    }
}
