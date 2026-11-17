package com.springboot.cloud.cagr.workflow.web.admin;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.springboot.cloud.cagr.workflow.exception.CatalogCodeNotFoundException;
import com.springboot.cloud.cagr.workflow.exception.ConsolidationNotFoundException;
import com.springboot.cloud.cagr.workflow.exception.FlowNotFoundException;
import com.springboot.cloud.cagr.workflow.exception.FlujoCodigoDuplicadoException;
import com.springboot.cloud.cagr.workflow.exception.NodoOperacionInvalidaException;
import com.springboot.cloud.cagr.workflow.exception.TipoMetadatoNotFoundException;
import com.springboot.cloud.cagr.workflow.exception.WorkflowEngineException;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ErrorResponse;

/**
 * Mapea las excepciones del motor a códigos HTTP para las rutas
 * administrativas de {@link AdminFlowController}. Cuerpo uniforme
 * {@code {codigo, mensaje, detalles[]}} — distinto del sobre
 * {@code ApiResponse} que usa {@code GlobalExceptionHandler} de
 * ms-commons para el resto del ecosistema (ver CLAUDE.md, "Validacion y
 * publicacion" para el porque de esta decision).
 *
 * <p>No re-declara handlers para {@code MethodArgumentNotValidException}
 * ni {@code ConstraintViolationException}: esos ya los cubre el advice
 * de ms-commons (activo automaticamente, ver
 * {@code CustomAuditAccessAutoConfiguration}-style registro vía
 * {@code AutoConfiguration.imports}), y declarar dos {@code @ControllerAdvice}
 * para el mismo tipo de excepcion sin {@code @Order} explicito es
 * ambiguo.</p>
 *
 * <p>Los rechazos de negocio esperados (409 conflicto de estado, 422
 * validacion fallida de {@code publicar}) NO pasan por aqui: el
 * controller los construye directamente inspeccionando
 * {@code PublicacionResultado}, porque no son excepcionales, son un
 * resultado de negocio previsto (ver Javadoc de
 * {@code FlowPublicationService.publicar}).</p>
 *
 * <p><b>{@code @Order(HIGHEST_PRECEDENCE)}</b> — retrofit necesario
 * (hallado al implementar {@code OnboardingExceptionHandler}, ver su
 * Javadoc para el detalle): sin esto, la precedencia de este advice
 * frente al catch-all {@code Exception.class} SIN {@code basePackages}
 * de {@code GlobalExceptionHandler} (ms-commons) no estaba garantizada
 * — ambos quedaban en {@code LOWEST_PRECEDENCE}, y Spring se queda con
 * el primer advice aplicable que matchee, no con el más específico.
 * Sin este `@Order`, el 404/500 propio de {@code AdminFlowController}
 * podía estar cayendo silenciosamente en el 500 genérico de
 * ms-commons — nunca se detectó porque ningún test de este controller
 * pasa por HTTP real (todos llaman al servicio directo).</p>
 */
@RestControllerAdvice(basePackages = "com.springboot.cloud.cagr.workflow.web.admin")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AdminFlowExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(AdminFlowExceptionHandler.class);

    @ExceptionHandler(FlowNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleFlowNotFound(FlowNotFoundException ex) {
        log.warn("Flujo o version no encontrada: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("FLOW_NOT_FOUND", ex.getMessage(), List.of()));
    }

    /** Agregado junto con {@code AdminConsolidationController} — no existe fila de pr_consolidacion para el id. */
    @ExceptionHandler(ConsolidationNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleConsolidationNotFound(ConsolidationNotFoundException ex) {
        log.warn("Consolidacion no encontrada: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("CONSOLIDATION_NOT_FOUND", ex.getMessage(), List.of()));
    }

    /**
     * Agregado junto con {@code AdminConsolidationController}: es la primera ruta administrativa que
     * acepta un codigo de catalogo directamente desde un parametro HTTP ({@code ?estado=}) — un
     * codigo invalido es un error del llamador (400), no un fallo interno del motor (el catch-all de
     * abajo lo mapearia a 500 si no se declarara este handler mas especifico primero).
     */
    @ExceptionHandler(CatalogCodeNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleCatalogCodeNotFound(CatalogCodeNotFoundException ex) {
        log.warn("Codigo de catalogo invalido en una ruta administrativa: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse("CODIGO_CATALOGO_INVALIDO", ex.getMessage(), List.of()));
    }

    /** Agregado junto con {@code AdminMetadatosController} — no existe wf_tipo_paso/wf_tipo_accion con el renderKey/handlerKey pedido. */
    @ExceptionHandler(TipoMetadatoNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleTipoMetadatoNotFound(TipoMetadatoNotFoundException ex) {
        log.warn("Tipo de metadato no encontrado: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("TIPO_METADATO_NOT_FOUND", ex.getMessage(), List.of()));
    }

    /**
     * Agregado junto con {@code FlujoAdminService} (Prioridad 3 de la API administrativa de
     * flujos): crear/duplicar un proceso con un codigo que ya existe.
     */
    @ExceptionHandler(FlujoCodigoDuplicadoException.class)
    public ResponseEntity<ErrorResponse> handleFlujoCodigoDuplicado(FlujoCodigoDuplicadoException ex) {
        log.warn("Codigo de flujo duplicado: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("FLUJO_CODIGO_DUPLICADO", ex.getMessage(), List.of()));
    }

    /**
     * Agregado junto con {@code AdminNodoController} (CRUD de nodos, Prompt 2): todos los
     * rechazos duros del recalculo de arbol (ciclos, GRUPO sin hijos activos, padre inactivo,
     * config_json invalido, etc.) comparten este unico tipo, distinguidos por {@code
     * ex.getCodigo()} -- ver Javadoc de {@code NodoOperacionInvalidaException}.
     */
    @ExceptionHandler(NodoOperacionInvalidaException.class)
    public ResponseEntity<ErrorResponse> handleNodoOperacionInvalida(NodoOperacionInvalidaException ex) {
        log.warn("Operacion de CRUD de nodos rechazada ({}): {}", ex.getCodigo(), ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse(ex.getCodigo(), ex.getMessage(), List.of()));
    }

    /** Catch-all para el resto de la jerarquia del motor — no deberia llegar aqui en circunstancias normales. */
    @ExceptionHandler(WorkflowEngineException.class)
    public ResponseEntity<ErrorResponse> handleWorkflowEngine(WorkflowEngineException ex) {
        log.error("Error inesperado del motor de workflow en una ruta administrativa", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("WORKFLOW_ENGINE_ERROR", "Error interno del motor de workflow", List.of()));
    }
}
