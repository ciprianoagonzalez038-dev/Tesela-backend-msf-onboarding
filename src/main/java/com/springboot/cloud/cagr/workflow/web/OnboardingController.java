package com.springboot.cloud.cagr.workflow.web;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.workflow.engine.IdempotencyService;
import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.EstructuraFlujo;
import com.springboot.cloud.cagr.workflow.engine.model.IdempotencyOutcome;
import com.springboot.cloud.cagr.workflow.engine.model.IdempotentResult;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.engine.model.PasoResultado;
import com.springboot.cloud.cagr.workflow.engine.model.PasoVista;
import com.springboot.cloud.cagr.workflow.engine.model.ReintentoResultado;
import com.springboot.cloud.cagr.workflow.exception.CooldownActivoException;
import com.springboot.cloud.cagr.workflow.web.dto.CrearInstanciaRequest;
import com.springboot.cloud.cagr.workflow.web.dto.EnviarPasoRequest;
import com.springboot.cloud.cagr.workflow.web.dto.ErrorCampoResponse;
import com.springboot.cloud.cagr.workflow.web.dto.ErrorResponse;
import com.springboot.cloud.cagr.workflow.web.dto.EstructuraFlujoResponse;
import com.springboot.cloud.cagr.workflow.web.dto.EtapaEstructuraResponse;
import com.springboot.cloud.cagr.workflow.web.dto.InstanciaResponse;
import com.springboot.cloud.cagr.workflow.web.dto.PasoProgreso;
import com.springboot.cloud.cagr.workflow.web.dto.PasoResponse;
import com.springboot.cloud.cagr.workflow.web.dto.PasoResultadoResponse;
import com.springboot.cloud.cagr.workflow.web.dto.PasoResultadoResponse.ResultadoTipo;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

/**
 * Rutas de EJECUCIÓN del flujo — crear instancia, consultar/enviar/reintentar
 * un paso. Las invoca directamente el frontend Flutter (o cualquier
 * cliente final), a diferencia de {@code AdminFlowController}
 * (administrativas).
 *
 * <p><b>SIN AUTENTICACIÓN — ver CLAUDE.md, "BLOQUEANTES DE DESPLIEGUE".</b>
 * Cualquiera que conozca o adivine un {@code instanciaId} puede consultar
 * y avanzar esa instancia. El {@code instanciaId} es un UUID no
 * adivinable, pero eso NO es autorización. Este servicio no debe
 * desplegarse en ningún ambiente accesible desde Internet hasta que
 * exista el filtro de sesión contra el Authorization Server del
 * ecosistema.</p>
 */
@RestController
@RequestMapping("/api/v1/onboarding")
@Tag(name = "Onboarding — ejecución", description = "Crear instancia, consultar/enviar/reintentar un paso del flujo.")
public class OnboardingController {

    private static final Logger log = LoggerFactory.getLogger(OnboardingController.class);

    private final WorkflowEngine workflowEngine;
    private final IdempotencyService idempotencyService;
    private final InstanceExecutionRateLimiter instanceExecutionRateLimiter;
    private final ObjectMapper objectMapper;

    public OnboardingController(
            WorkflowEngine workflowEngine,
            IdempotencyService idempotencyService,
            InstanceExecutionRateLimiter instanceExecutionRateLimiter,
            ObjectMapper objectMapper) {
        this.workflowEngine = workflowEngine;
        this.idempotencyService = idempotencyService;
        this.instanceExecutionRateLimiter = instanceExecutionRateLimiter;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/instancias")
    @Operation(summary = "Crea una instancia nueva del flujo indicado y devuelve su primer paso",
            parameters = @Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER, required = false,
                    description = "Clave opcional para que un reintento de red no cree una segunda instancia"))
    public ResponseEntity<Object> crearInstancia(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CrearInstanciaRequest request,
            HttpServletRequest httpRequest) {

        DatosOrigen origen = new DatosOrigen(
                request.referenciaExterna(), request.deviceId(), extraerIp(httpRequest), httpRequest.getHeader("User-Agent"));
        JsonNode peticionJson = objectMapper.valueToTree(request);

        IdempotencyOutcome<InstanciaResponse> outcome = idempotencyService.ejecutar(
                "CREAR_INSTANCIA", idempotencyKey, null, peticionJson,
                () -> {
                    InstanciaVista vista = workflowEngine.crearInstancia(request.codigoFlujo(), origen);
                    return new IdempotentResult<>(aInstanciaResponse(vista), HttpStatus.CREATED.value());
                });

        return respuestaDesdeOutcome(outcome);
    }

    @GetMapping("/instancias/{instanciaId}")
    @Operation(summary = "Consulta el estado y paso actual de una instancia",
            description = "Sirve para reanudar sesion y, MUY IMPORTANTE, como POLLING DE RESPALDO "
                    + "obligatorio por diseño: el broker STOMP en memoria (ver messaging/WebSocketConfig) "
                    + "no funciona entre multiples instancias del microservicio, asi que la notificacion "
                    + "WebSocket puede perderse. El cliente DEBE seguir consultando este endpoint "
                    + "periodicamente mientras espera un paso asincrono, no depender solo del WebSocket.")
    public ResponseEntity<InstanciaResponse> obtenerInstancia(@PathVariable String instanciaId) {
        verificarRateLimit(instanciaId);
        InstanciaVista vista = workflowEngine.obtenerInstancia(instanciaId);
        return ResponseEntity.ok(aInstanciaResponse(vista));
    }

    @GetMapping("/instancias/{instanciaId}/estructura")
    @Operation(summary = "Estructura completa de etapas de la version que esta instancia esta ejecutando",
            description = "Pensado para pedirse UNA sola vez y cachearse del lado cliente (una version "
                    + "publicada es inmutable) — para construir un stepper dinamico sin hardcodear la "
                    + "cantidad de pasos por etapa. La posicion ACTUAL del usuario sigue viniendo en "
                    + "PasoResponse.progreso de cada respuesta de paso, no aqui.")
    public ResponseEntity<EstructuraFlujoResponse> estructura(@PathVariable String instanciaId) {
        verificarRateLimit(instanciaId);
        EstructuraFlujo estructura = workflowEngine.obtenerEstructura(instanciaId);
        return ResponseEntity.ok(aEstructuraResponse(estructura));
    }

    @PostMapping("/instancias/{instanciaId}/pasos/{codigoNodo}")
    @Operation(summary = "Envia la salida del paso actual; avanza, suspende o rechaza segun el resultado",
            parameters = @Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER, required = false))
    public ResponseEntity<Object> enviarPaso(
            @PathVariable String instanciaId,
            @PathVariable String codigoNodo,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody EnviarPasoRequest request) {

        verificarRateLimit(instanciaId);
        JsonNode peticionJson = objectMapper.valueToTree(request);

        IdempotencyOutcome<PasoResultadoResponse> outcome = idempotencyService.ejecutar(
                "ENVIAR_PASO", idempotencyKey, instanciaId, peticionJson,
                () -> {
                    PasoResultado resultado = workflowEngine.enviarPaso(instanciaId, codigoNodo, request.salida());
                    return aResultadoIdempotente(instanciaId, resultado);
                });

        return respuestaDesdeOutcome(outcome);
    }

    @PostMapping("/instancias/{instanciaId}/pasos/{codigoNodo}/reintentar")
    @Operation(summary = "Reenvia (correo/SMS) del paso actual — 'reenviar codigo'/'reenviar correo'",
            description = "Redespacha AL_ENTRAR sobre el nodo actual sin crear un intento nuevo del paso. "
                    + "Respeta el cooldown/maxReenvios del handler (ej. OtpSendHandler): si se supera, "
                    + "devuelve 429 con el header Retry-After.",
            parameters = @Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER, required = false))
    public ResponseEntity<Object> reintentarPaso(
            @PathVariable String instanciaId,
            @PathVariable String codigoNodo,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {

        verificarRateLimit(instanciaId);
        JsonNode peticionJson = objectMapper.createObjectNode();

        IdempotencyOutcome<PasoResponse> outcome = idempotencyService.ejecutar(
                "REINTENTAR_PASO", idempotencyKey, instanciaId, peticionJson,
                () -> {
                    ReintentoResultado resultado = workflowEngine.reintentarPaso(instanciaId, codigoNodo);
                    if (!resultado.exito()) {
                        // Lanza a proposito (ver Javadoc de CooldownActivoException): un cooldown es
                        // dependiente del tiempo, no se cachea como respuesta idempotente permanente.
                        throw new CooldownActivoException(
                                resultado.errorCodigo(), resultado.errorMensaje(),
                                resultado.retryAfterSegundos() != null ? resultado.retryAfterSegundos() : 60);
                    }
                    return new IdempotentResult<>(aPasoResponse(resultado.pasoActual()), HttpStatus.OK.value());
                });

        return respuestaDesdeOutcome(outcome);
    }

    /**
     * Rechaza con 429 (reutiliza {@link CooldownActivoException} — ya mapeada a 429 + Retry-After
     * y a liberar la fila de idempotencia, mismo razonamiento: un rate limit es dependiente del
     * tiempo, no debe cachearse como respuesta idempotente permanente) si esta instancia supero
     * {@link ExecutionRateLimitProperties#getMaxPeticionesPorMinuto()}. Ver CLAUDE.md, "Reenvio de
     * pasos asincronos" para el incidente que motivo este limite.
     */
    private void verificarRateLimit(String instanciaId) {
        if (!instanceExecutionRateLimiter.permitir(instanciaId)) {
            long segundosParaReintentar = instanceExecutionRateLimiter.segundosParaReintentar(instanciaId);
            log.warn(
                    "Rate limit de ejecucion excedido para instancia '{}'; reintentar en {} s",
                    instanciaId, segundosParaReintentar);
            throw new CooldownActivoException(
                    "RATE_LIMIT_EXCEEDED",
                    "Se supero el limite de peticiones por minuto para esta instancia.",
                    (int) segundosParaReintentar);
        }
    }

    // ── Idempotencia: traduccion comun de IdempotencyOutcome a ResponseEntity ──

    private ResponseEntity<Object> respuestaDesdeOutcome(IdempotencyOutcome<?> outcome) {
        return switch (outcome.estado()) {
            case EN_PROCESO -> ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse(
                    "IDEMPOTENCY_EN_PROCESO", "Ya hay una peticion en curso con esta Idempotency-Key.", List.of()));
            case CONFLICTO_HUELLA -> ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(new ErrorResponse(
                    "IDEMPOTENCY_HUELLA_CONFLICTO",
                    "La misma Idempotency-Key ya se uso con un cuerpo de peticion distinto.", List.of()));
            case EJECUTADA -> ResponseEntity.status(outcome.estadoHttp()).body(outcome.resultado());
            case REPETIDA -> ResponseEntity.status(outcome.estadoHttp()).body(outcome.respuestaAlmacenada());
        };
    }

    // ── Mapeo manual (sin MapStruct, consistente con el resto del ecosistema) ─

    private IdempotentResult<PasoResultadoResponse> aResultadoIdempotente(String instanciaId, PasoResultado resultado) {
        String estadoInstancia = workflowEngine.obtenerInstancia(instanciaId).estadoCodigo();
        List<ErrorCampoResponse> errores = aErrores(resultado);
        ResultadoTipo tipo = aResultadoTipo(resultado.estado());
        int estadoHttp = resultado.estado() == PasoResultado.Estado.SCHEMA_INVALIDO
                ? HttpStatus.UNPROCESSABLE_ENTITY.value() : HttpStatus.OK.value();
        PasoResultadoResponse respuesta = new PasoResultadoResponse(
                tipo, aPasoResponse(resultado.pasoSiguiente()), errores, estadoInstancia);
        return new IdempotentResult<>(respuesta, estadoHttp);
    }

    private List<ErrorCampoResponse> aErrores(PasoResultado resultado) {
        if (resultado.erroresSchema() != null) {
            return resultado.erroresSchema().stream()
                    .map(e -> new ErrorCampoResponse(e.campo(), e.codigo(), e.mensaje()))
                    .toList();
        }
        if (resultado.errorCodigo() != null) {
            return List.of(new ErrorCampoResponse(null, resultado.errorCodigo(), resultado.errorMensaje()));
        }
        return List.of();
    }

    private ResultadoTipo aResultadoTipo(PasoResultado.Estado estado) {
        return switch (estado) {
            case AVANZA -> ResultadoTipo.COMPLETADO;
            case SUSPENDIDO -> ResultadoTipo.SUSPENDIDO;
            case FALLIDO -> ResultadoTipo.FALLIDO;
            case SCHEMA_INVALIDO -> ResultadoTipo.VALIDACION_FALLIDA;
            case INSTANCIA_COMPLETADA -> ResultadoTipo.FINALIZADO;
        };
    }

    private InstanciaResponse aInstanciaResponse(InstanciaVista vista) {
        return new InstanciaResponse(vista.instanciaId(), vista.estadoCodigo(), vista.expiraEn(), aPasoResponse(vista.pasoActual()));
    }

    private PasoResponse aPasoResponse(PasoVista vista) {
        if (vista == null) {
            return null;
        }
        JsonNode config = vista.configJson();
        String titulo = null;
        if (config != null && config.hasNonNull("ui") && config.get("ui").hasNonNull("tituloKey")) {
            titulo = config.get("ui").get("tituloKey").asText(null);
        }
        PasoProgreso progreso = new PasoProgreso(vista.indicePaso(), vista.totalPasos(), vista.codigoGrupo(), vista.nombreGrupo());
        return new PasoResponse(vista.codigoNodo(), vista.renderKey(), titulo, config, vista.entradaJson(), vista.asincrono(), progreso);
    }

    private EstructuraFlujoResponse aEstructuraResponse(EstructuraFlujo estructura) {
        List<EtapaEstructuraResponse> etapas = estructura.etapas().stream()
                .map(e -> new EtapaEstructuraResponse(e.codigo(), e.nombre(), e.totalPasos()))
                .toList();
        return new EstructuraFlujoResponse(estructura.codigoFlujo(), estructura.version(), etapas);
    }

    /** Respeta X-Forwarded-For (este servicio corre detras del gateway) — primer valor de la lista, si viene. */
    private String extraerIp(HttpServletRequest request) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return forwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
