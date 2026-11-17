package com.springboot.cloud.cagr.workflow.web.publico;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.springboot.cloud.cagr.workflow.domain.PrEventoToken;
import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.action.handler.OnboardingValidationProperties;
import com.springboot.cloud.cagr.workflow.repository.PrEventoTokenRepository;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Callback público y ANÓNIMO por diseño: lo invoca el NAVEGADOR del
 * usuario al hacer clic en el link del correo de validación — no hay
 * (ni puede haber) un {@code Authorization} header aquí. El token de un
 * solo uso, de vigencia corta, comparado por hash, ES la única
 * credencial (ver CLAUDE.md, "BLOQUEANTES DE DESPLIEGUE").
 *
 * <p><b>Nunca revela el motivo técnico de un rechazo</b>: token
 * inexistente, vencido, ya consumido o de propósito incorrecto
 * redirigen TODOS al mismo destino con el mismo motivo genérico —
 * decirle a un atacante "ese token venció" en vez de "no existe" le
 * regala información para afinar un ataque.</p>
 */
@RestController
@RequestMapping(PublicCallbackController.BASE)
@Tag(name = "Callback público", description = "Callback anónimo invocado por el navegador desde el link de validación de correo.")
public class PublicCallbackController {

    /**
     * Ruta real de este controller, expuesta como constantes compile-time para que
     * {@code EmailValidationSendHandler} construya el enlace de validación a partir de la MISMA
     * fuente — no de una property de texto libre sin relación alguna con esta anotación (ver
     * CLAUDE.md, incidente del 500 en el callback: la property y la ruta se habían desincronizado
     * sin que nada lo detectara).
     */
    public static final String BASE = "/api/v1/publico";
    public static final String RUTA_VALIDACION_CORREO = "/validacion-correo";
    public static final String RUTA_VALIDACION_CORREO_ABSOLUTA = BASE + RUTA_VALIDACION_CORREO;

    private static final Logger log = LoggerFactory.getLogger(PublicCallbackController.class);
    private static final String PROPOSITO_VALIDACION_CORREO = "VALIDACION_CORREO";

    private final PrEventoTokenRepository prEventoTokenRepository;
    private final WorkflowEngine workflowEngine;
    private final OnboardingValidationProperties validationProperties;
    private final CallbackRateLimiter rateLimiter;

    public PublicCallbackController(
            PrEventoTokenRepository prEventoTokenRepository,
            WorkflowEngine workflowEngine,
            OnboardingValidationProperties validationProperties,
            CallbackRateLimiter rateLimiter) {
        this.prEventoTokenRepository = prEventoTokenRepository;
        this.workflowEngine = workflowEngine;
        this.validationProperties = validationProperties;
        this.rateLimiter = rateLimiter;
    }

    @GetMapping(RUTA_VALIDACION_CORREO)
    @Transactional
    @Operation(summary = "Procesa el link de validación de correo y redirige a éxito o error",
            description = "Anónimo — invocado directamente por el navegador. Nunca devuelve un cuerpo JSON, "
                    + "siempre una redirección 302 (a VALIDACION_URL_EXITO o VALIDACION_URL_ERROR).")
    public ResponseEntity<Void> validarCorreo(@RequestParam String token, HttpServletRequest request) {
        String ip = extraerIp(request);

        if (!rateLimiter.permitir(ip)) {
            log.warn("Callback de validacion de correo: rate limit excedido para IP '{}'", ip);
            return redirigirAError("demasiados_intentos");
        }

        try {
            String hash = sha256Hex(token);
            Optional<PrEventoToken> encontrado = prEventoTokenRepository.findByTokenHash(hash);
            if (encontrado.isEmpty()) {
                log.info("Callback de validacion de correo: token no encontrado");
                return redirigirAError("invalido");
            }

            PrEventoToken evento = encontrado.get();
            // Redundante con el WHERE de findByTokenHash (ya es un lookup por hash exacto), pero
            // se replica el mismo patron de comparacion en tiempo constante que OtpVerifyHandler
            // ya usa, en vez de confiar unicamente en la igualdad de SQL.
            boolean hashCoincide = MessageDigest.isEqual(
                    hash.getBytes(StandardCharsets.UTF_8), evento.getTokenHash().getBytes(StandardCharsets.UTF_8));
            boolean valido = hashCoincide
                    && evento.getConsumidoEn() == null
                    && evento.getExpiraEn() != null && evento.getExpiraEn().isAfter(LocalDateTime.now())
                    && PROPOSITO_VALIDACION_CORREO.equals(evento.getProposito());

            if (!valido) {
                log.info("Callback de validacion de correo: token invalido (vencido, consumido o proposito incorrecto)");
                return redirigirAError("invalido");
            }

            evento.setConsumidoEn(LocalDateTime.now());
            evento.setIpConsumo(ip);
            prEventoTokenRepository.save(evento);

            workflowEngine.completarEventoExterno(evento.getInstancia().getId(), evento.getNodoInstancia().getId());

            log.info("Callback de validacion de correo: token consumido, evento externo completado");
            return redirigirA(validationProperties.getUrlExito());
        } catch (RuntimeException e) {
            // Cualquier fallo no previsto tambien redirige a error — este endpoint jamas debe
            // dejar escapar un stacktrace ni un 500 a un navegador anonimo.
            log.error("Error inesperado procesando el callback de validacion de correo", e);
            return redirigirAError("invalido");
        }
    }

    private ResponseEntity<Void> redirigirAError(String motivo) {
        return redirigirA(validationProperties.getUrlError() + "?motivo=" + motivo);
    }

    private ResponseEntity<Void> redirigirA(String url) {
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(url)).build();
    }

    private String extraerIp(HttpServletRequest request) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return forwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private String sha256Hex(String texto) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(texto.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible en esta JVM", e);
        }
    }
}
