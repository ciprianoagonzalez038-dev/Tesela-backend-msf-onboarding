package com.springboot.cloud.cagr.workflow.web;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.springboot.cloud.cagr.workflow.exception.CooldownActivoException;
import com.springboot.cloud.cagr.workflow.exception.FlowInactiveException;
import com.springboot.cloud.cagr.workflow.exception.FlowNotFoundException;
import com.springboot.cloud.cagr.workflow.exception.HandlerNotFoundException;
import com.springboot.cloud.cagr.workflow.exception.InstanceExpiredException;
import com.springboot.cloud.cagr.workflow.exception.InstanceNotFoundException;
import com.springboot.cloud.cagr.workflow.exception.InvalidStepException;
import com.springboot.cloud.cagr.workflow.exception.MaxIntentosExcedidoException;
import com.springboot.cloud.cagr.workflow.exception.StepAwaitingExternalEventException;
import com.springboot.cloud.cagr.workflow.web.dto.ErrorResponse;
import com.springboot.cloud.cagr.workflow.web.publico.PublicCallbackController;

/**
 * Mapea las excepciones del motor a códigos HTTP para las rutas de
 * EJECUCIÓN ({@link OnboardingController}). Cuerpo uniforme
 * {@code {codigo, mensaje, detalles[]}} — mismo contrato que
 * {@code web.admin.dto.ErrorResponse}, pero es una clase de DTO propia
 * (ver su Javadoc).
 *
 * <p><b>{@code assignableTypes}, no {@code basePackages}</b>: este
 * paquete (`web`) es el paquete PADRE de `web.admin` — un
 * {@code basePackages = "...workflow.web"} también alcanzaría a
 * {@code AdminFlowController}, compitiendo con
 * {@code AdminFlowExceptionHandler} por el mismo tipo de excepción
 * ({@code WorkflowEngineException}) de forma ambigua. {@code assignableTypes}
 * evita esa ambigüedad por construcción, sin depender del layout de
 * paquetes.</p>
 *
 * <p><b>{@code @Order(HIGHEST_PRECEDENCE)} — no es cosmético, corrige una
 * colisión real con {@code GlobalExceptionHandler} de ms-commons.</b>
 * Ese advice NO tiene {@code basePackages} (aplica a TODOS los
 * controllers) y tiene un catch-all {@code Exception.class} → 500.
 * Spring resuelve qué advice usa por orden de bean y se queda con el
 * PRIMER advice aplicable que tenga algún método que matchee — sin
 * `@Order`, ambos advices quedan en {@code LOWEST_PRECEDENCE} y el
 * desempate depende del orden de registro de beans, no garantizado. Sin
 * este `@Order`, una {@code InstanceNotFoundException} podría estar
 * cayendo silenciosamente en el catch-all de ms-commons (500 genérico)
 * en vez del 404 que este advice pretende dar. Mismo fix aplicado, por
 * la misma razón, en {@code AdminFlowExceptionHandler}.</p>
 */
@RestControllerAdvice(assignableTypes = {OnboardingController.class, PublicCallbackController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class OnboardingExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(OnboardingExceptionHandler.class);

    @ExceptionHandler(InstanceNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleInstanceNotFound(InstanceNotFoundException ex) {
        log.warn("Instancia no encontrada: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("INSTANCE_NOT_FOUND", ex.getMessage(), List.of()));
    }

    @ExceptionHandler(FlowNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleFlowNotFound(FlowNotFoundException ex) {
        log.warn("Flujo no encontrado: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("FLOW_NOT_FOUND", ex.getMessage(), List.of()));
    }

    /**
     * El flujo existe pero {@code wf_flujo.activo=false} (ver CLAUDE.md, "wf_flujo.activo") --
     * 409, no 404: el recurso existe, la accion (crear una instancia nueva) no esta permitida
     * ahora. Codigo distinto de {@code FLOW_NOT_FOUND} a proposito, pedido explicito del usuario.
     */
    @ExceptionHandler(FlowInactiveException.class)
    public ResponseEntity<ErrorResponse> handleFlowInactive(FlowInactiveException ex) {
        log.warn("Flujo desactivado, instancia rechazada: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("FLOW_INACTIVE", ex.getMessage(), List.of()));
    }

    @ExceptionHandler(InvalidStepException.class)
    public ResponseEntity<ErrorResponse> handleInvalidStep(InvalidStepException ex) {
        log.warn("Paso invalido: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("INVALID_STEP", ex.getMessage(), List.of()));
    }

    /**
     * Reenvio de un paso asincrono ya EN_PROCESO — codigo distinguible del {@code INVALID_STEP}
     * generico (ver Javadoc de {@link StepAwaitingExternalEventException}). Mismo 409 que
     * {@code INVALID_STEP}, pero el cliente puede diferenciarlos por {@code codigo}.
     */
    @ExceptionHandler(StepAwaitingExternalEventException.class)
    public ResponseEntity<ErrorResponse> handleStepAwaitingExternalEvent(StepAwaitingExternalEventException ex) {
        log.info("Paso en espera de evento externo, reenvio rechazado: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse(ex.getErrorCodigo(), ex.getMessage(), List.of()));
    }

    @ExceptionHandler(InstanceExpiredException.class)
    public ResponseEntity<ErrorResponse> handleInstanceExpired(InstanceExpiredException ex) {
        log.warn("Instancia expirada: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.GONE)
                .body(new ErrorResponse("INSTANCE_EXPIRED", ex.getMessage(), List.of()));
    }

    @ExceptionHandler(CooldownActivoException.class)
    public ResponseEntity<ErrorResponse> handleCooldownActivo(CooldownActivoException ex) {
        log.info("Cooldown activo: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSegundos()))
                .body(new ErrorResponse(ex.getErrorCodigo(), ex.getMessage(), List.of()));
    }

    /**
     * Tope duro de intentos por paso (ver Javadoc de {@link MaxIntentosExcedidoException}) —
     * defensa en profundidad independiente del rate limit por instancia
     * ({@link CooldownActivoException} con codigo {@code RATE_LIMIT_EXCEEDED}): el rate limit
     * acota la FRECUENCIA, este acota el TOTAL. No es temporal, asi que no lleva {@code Retry-After}.
     */
    @ExceptionHandler(MaxIntentosExcedidoException.class)
    public ResponseEntity<ErrorResponse> handleMaxIntentosExcedido(MaxIntentosExcedidoException ex) {
        log.warn("Limite de intentos excedido: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(new ErrorResponse(ex.getErrorCodigo(), ex.getMessage(), List.of()));
    }

    /** Catch-all del motor — no deberia llegar aqui en circunstancias normales (ver Javadoc de HandlerNotFoundException). */
    @ExceptionHandler(HandlerNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleHandlerNotFound(HandlerNotFoundException ex) {
        log.error("Handler no encontrado en ejecucion (deberia haberlo atrapado R16 al publicar): {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("HANDLER_NOT_FOUND", "Error interno del motor de workflow", List.of()));
    }
}
