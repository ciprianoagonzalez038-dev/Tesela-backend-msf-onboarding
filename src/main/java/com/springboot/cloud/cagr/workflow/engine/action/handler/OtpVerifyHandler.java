package com.springboot.cloud.cagr.workflow.engine.action.handler;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.springboot.cloud.cagr.workflow.domain.PrEventoToken;
import com.springboot.cloud.cagr.workflow.domain.PrInstancia;
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.engine.action.ActionContext;
import com.springboot.cloud.cagr.workflow.engine.action.ActionResult;
import com.springboot.cloud.cagr.workflow.engine.action.StepActionHandler;
import com.springboot.cloud.cagr.workflow.repository.PrEventoTokenRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;

/**
 * Verifica el codigo OTP digitado contra el token vigente (no consumido)
 * de proposito {@code OTP} para la instancia. {@code maxIntentos} viene
 * de {@code wf_nodo_accion.config_json}. El conteo de intentos reutiliza
 * {@code PrNodoInstancia.intentos} — columna que YA existe y que
 * {@code WorkflowEngine.enviarPaso} incrementa antes de despachar
 * {@code AL_ENVIAR} en cada intento del paso; no se agrega columna nueva
 * (el esquema no se modifica en este prompt).
 */
@Component
public class OtpVerifyHandler implements StepActionHandler {

    private static final Logger log = LoggerFactory.getLogger(OtpVerifyHandler.class);
    private static final String PROPOSITO = "OTP";
    private static final int MAX_INTENTOS_DEFECTO = 3;

    private final PrEventoTokenRepository prEventoTokenRepository;
    private final PrNodoInstanciaRepository prNodoInstanciaRepository;
    private final PrInstanciaRepository prInstanciaRepository;

    public OtpVerifyHandler(
            PrEventoTokenRepository prEventoTokenRepository,
            PrNodoInstanciaRepository prNodoInstanciaRepository,
            PrInstanciaRepository prInstanciaRepository) {
        this.prEventoTokenRepository = prEventoTokenRepository;
        this.prNodoInstanciaRepository = prNodoInstanciaRepository;
        this.prInstanciaRepository = prInstanciaRepository;
    }

    @Override
    public String handlerKey() {
        return "OTP_VERIFY";
    }

    @Override
    public ActionResult execute(ActionContext ctx) {
        JsonNode configAccion = ctx.configAccion();
        int maxIntentos = configAccion != null ? configAccion.path("maxIntentos").asInt(MAX_INTENTOS_DEFECTO) : MAX_INTENTOS_DEFECTO;

        PrNodoInstancia nodoInstancia = prNodoInstanciaRepository.findById(ctx.nodoInstanciaId())
                .orElseThrow(() -> new IllegalStateException("No existe pr_nodo_instancia con id " + ctx.nodoInstanciaId()));
        int intentoActual = nodoInstancia.getIntentos() != null ? nodoInstancia.getIntentos() : 0;
        if (intentoActual > maxIntentos) {
            log.warn("OTP_VERIFY: maxIntentos ({}) superado para instancia '{}' (intento actual {})",
                    maxIntentos, ctx.instanciaId(), intentoActual);
            return ActionResult.fallo(
                    "OTP_MAX_INTENTOS_SUPERADO",
                    "Se supero el maximo de " + maxIntentos + " intentos de verificacion de OTP");
        }

        Optional<PrEventoToken> tokenVigente = prEventoTokenRepository
                .findTopByInstanciaIdAndPropositoAndConsumidoEnIsNullOrderByCreadoEnDesc(ctx.instanciaId(), PROPOSITO);
        if (tokenVigente.isEmpty()) {
            return ActionResult.fallo("OTP_NO_SOLICITADO", "No hay un codigo OTP vigente para verificar en esta instancia");
        }
        PrEventoToken token = tokenVigente.get();

        if (token.getExpiraEn() != null && token.getExpiraEn().isBefore(LocalDateTime.now())) {
            return ActionResult.fallo("OTP_VENCIDO", "El codigo OTP vencio");
        }

        String codigoDigitado = ctx.salidaPaso() != null && ctx.salidaPaso().hasNonNull("codigo")
                ? ctx.salidaPaso().get("codigo").asText() : null;
        if (codigoDigitado == null) {
            return ActionResult.fallo("OTP_CODIGO_INCORRECTO", "No se envio un codigo para verificar");
        }

        String hashDigitado = TokenHasher.sha256Hex(codigoDigitado);
        boolean coincide = MessageDigest.isEqual(
                hashDigitado.getBytes(StandardCharsets.UTF_8),
                token.getTokenHash().getBytes(StandardCharsets.UTF_8));
        if (!coincide) {
            log.info("OTP_VERIFY: codigo incorrecto para instancia '{}'", ctx.instanciaId());
            return ActionResult.fallo("OTP_CODIGO_INCORRECTO", "El codigo OTP no es correcto");
        }

        PrInstancia instancia = prInstanciaRepository.getReferenceById(ctx.instanciaId());
        token.setConsumidoEn(LocalDateTime.now());
        token.setIpConsumo(instancia.getIp());
        prEventoTokenRepository.save(token);
        log.info("OTP_VERIFY: codigo verificado y token consumido para instancia '{}'", ctx.instanciaId());

        return ActionResult.exito();
    }
}
