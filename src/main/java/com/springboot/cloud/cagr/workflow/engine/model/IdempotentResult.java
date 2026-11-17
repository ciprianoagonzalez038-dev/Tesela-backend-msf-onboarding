package com.springboot.cloud.cagr.workflow.engine.model;

/**
 * Envoltorio que el {@code Supplier} pasado a
 * {@code IdempotencyService.ejecutar(...)} debe devolver: el valor real
 * de la operacion junto con el codigo HTTP que el controller pretende
 * responder. {@code IdempotencyService} persiste ambos en
 * {@code pr_idempotencia} (columnas {@code respuesta_json}/{@code estado_http})
 * para poder devolver la MISMA respuesta —cuerpo y codigo— ante un
 * reintento con la misma clave, sin reejecutar nada.
 *
 * <p>{@code estadoHttp} es {@code int} primitivo, no {@code HttpStatus}:
 * {@code engine/model/} son objetos de dominio del motor, sin
 * dependencia de tipos de Spring Web (mismo criterio que el resto del
 * paquete) — el llamador pasa {@code HttpStatus.CREATED.value()}
 * directamente.
 */
public record IdempotentResult<T>(T valor, int estadoHttp) {
}
