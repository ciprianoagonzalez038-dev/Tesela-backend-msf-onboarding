package com.springboot.cloud.cagr.workflow.engine.action.handler;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.workflow.domain.PrEventoToken;
import com.springboot.cloud.cagr.workflow.engine.action.ActionContext;
import com.springboot.cloud.cagr.workflow.engine.action.ActionResult;
import com.springboot.cloud.cagr.workflow.engine.action.StepActionHandler;
import com.springboot.cloud.cagr.workflow.repository.PrEventoTokenRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.web.publico.PublicCallbackController;

/**
 * Genera el token de un solo uso que valida el correo del usuario y (por
 * ahora) deja constancia en log de la URL que se le enviaria. El
 * {@code proposito}/{@code vigenciaSegundos} del token vienen de
 * {@code wf_nodo.config_json.token} (asi quedo sembrado en
 * {@code VALIDACION_CORREO} — no del {@code config_json} de la propia
 * accion, que solo trae {@code plantilla}/{@code canal}, datos de
 * presentacion para el futuro proveedor).
 *
 * <p><b>{@code cooldownSegundos}/{@code maxReenvios}</b>: mismo patron que
 * {@link OtpSendHandler} (mismas claves, mismo lugar —
 * {@code wf_nodo.config_json.ui}, misma consulta de tokens previos por
 * {@code (nodoInstanciaId, proposito)}) — ver CLAUDE.md, "Cooldown de
 * reenvio de correo de validacion". Antes de este cambio, el enlace de
 * validacion se podia reenviar sin limite alguno (el rate limit de
 * 60/min por instancia no evita 60 correos/min a la direccion de una
 * victima).</p>
 *
 * <p><b>Invalidacion de tokens anteriores</b>: al emitir un token nuevo,
 * los anteriores sin consumir para el mismo {@code (nodoInstanciaId,
 * proposito)} quedan marcados {@code consumido_en} — ver CLAUDE.md,
 * "Tokens de correo no se invalidan al reenviar". {@code
 * PublicCallbackController} busca por hash exacto, no por "el mas
 * reciente" (a diferencia de {@code OtpVerifyHandler}), asi que sin esto
 * TODOS los enlaces alguna vez emitidos para una instancia quedaban
 * utilizables en paralelo para siempre.</p>
 */
@Component
public class EmailValidationSendHandler implements StepActionHandler {

    private static final Logger log = LoggerFactory.getLogger(EmailValidationSendHandler.class);
    private static final int TOKEN_BYTES = 32;
    private static final int COOLDOWN_DEFECTO_SEGUNDOS = 60;
    private static final int MAX_REENVIOS_DEFECTO = 3;

    private final PrEventoTokenRepository prEventoTokenRepository;
    private final PrInstanciaRepository prInstanciaRepository;
    private final PrNodoInstanciaRepository prNodoInstanciaRepository;
    private final OnboardingValidationProperties validationProperties;
    private final ObjectMapper objectMapper;

    public EmailValidationSendHandler(
            PrEventoTokenRepository prEventoTokenRepository,
            PrInstanciaRepository prInstanciaRepository,
            PrNodoInstanciaRepository prNodoInstanciaRepository,
            OnboardingValidationProperties validationProperties,
            ObjectMapper objectMapper) {
        this.prEventoTokenRepository = prEventoTokenRepository;
        this.prInstanciaRepository = prInstanciaRepository;
        this.prNodoInstanciaRepository = prNodoInstanciaRepository;
        this.validationProperties = validationProperties;
        this.objectMapper = objectMapper;
    }

    @Override
    public String handlerKey() {
        return "EMAIL_VALIDATION_SEND";
    }

    @Override
    public ActionResult execute(ActionContext ctx) {
        JsonNode nodoConfig = ctx.nodo().getConfigJson() != null
                ? parseJson(ctx.nodo().getConfigJson()) : null;
        JsonNode tokenConfig = nodoConfig != null ? nodoConfig.get("token") : null;
        String proposito = tokenConfig != null ? tokenConfig.path("proposito").asText("VALIDACION_CORREO") : "VALIDACION_CORREO";
        int vigenciaSegundos = tokenConfig != null ? tokenConfig.path("vigenciaSegundos").asInt(1800) : 1800;

        JsonNode uiConfig = nodoConfig != null ? nodoConfig.get("ui") : null;
        int cooldownSegundos = uiConfig != null
                ? uiConfig.path("cooldownSegundos").asInt(COOLDOWN_DEFECTO_SEGUNDOS) : COOLDOWN_DEFECTO_SEGUNDOS;
        int maxReenvios = uiConfig != null
                ? uiConfig.path("maxReenvios").asInt(MAX_REENVIOS_DEFECTO) : MAX_REENVIOS_DEFECTO;

        List<PrEventoToken> previos = prEventoTokenRepository
                .findByNodoInstanciaIdAndPropositoOrderByCreadoEnDesc(ctx.nodoInstanciaId(), proposito);

        if (previos.size() >= maxReenvios) {
            return ActionResult.fallo(
                    "EMAIL_MAX_REENVIOS_SUPERADO",
                    "Se supero el maximo de " + maxReenvios + " reenvios de correo de validacion para este paso");
        }
        if (!previos.isEmpty()) {
            LocalDateTime masReciente = previos.get(0).getCreadoEn();
            long transcurridos = masReciente != null ? Duration.between(masReciente, LocalDateTime.now()).getSeconds() : Long.MAX_VALUE;
            if (transcurridos < cooldownSegundos) {
                int restanteSegundos = (int) (cooldownSegundos - transcurridos);
                return ActionResult.fallo(
                        "EMAIL_COOLDOWN_ACTIVO",
                        "Debe esperar " + restanteSegundos + " segundos mas antes de reenviar el correo de validacion",
                        restanteSegundos);
            }
        }

        JsonNode entrada = ctx.entradaResuelta();
        String destino = entrada != null && entrada.hasNonNull("destino") ? entrada.get("destino").asText() : null;
        if (destino == null) {
            return ActionResult.fallo(
                    "EMAIL_DESTINO_NO_RESUELTO",
                    "mapeo_entrada del nodo '" + ctx.nodo().getCodigo() + "' no resolvio un 'destino'");
        }

        LocalDateTime ahora = LocalDateTime.now();
        previos.stream()
                .filter(previo -> previo.getConsumidoEn() == null)
                .forEach(previo -> previo.setConsumidoEn(ahora));
        prEventoTokenRepository.saveAll(previos);

        String tokenPlano = TokenHasher.generarTokenBase64UrlSafe(TOKEN_BYTES);
        String tokenHash = TokenHasher.sha256Hex(tokenPlano);

        PrEventoToken evento = new PrEventoToken();
        evento.setId(UUID.randomUUID().toString());
        evento.setInstancia(prInstanciaRepository.getReferenceById(ctx.instanciaId()));
        evento.setNodoInstancia(prNodoInstanciaRepository.getReferenceById(ctx.nodoInstanciaId()));
        evento.setTokenHash(tokenHash);
        evento.setProposito(proposito);
        evento.setExpiraEn(ahora.plusSeconds(vigenciaSegundos));
        prEventoTokenRepository.save(evento);

        String urlValidacion = validationProperties.getOrigenPublico()
                + PublicCallbackController.RUTA_VALIDACION_CORREO_ABSOLUTA + "?token=" + tokenPlano;

        // TODO: aqui va la llamada al servicio real de envio de correo (proveedor SMTP/API
        // transaccional). Mientras no exista, se deja constancia en log para poder probar el
        // flujo manualmente end-to-end.
        log.info("EMAIL_VALIDATION_SEND: destino='{}' urlValidacion='{}' instancia='{}'",
                destino, urlValidacion, ctx.instanciaId());

        return ActionResult.suspender();
    }

    private JsonNode parseJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON invalido en config_json: " + json, e);
        }
    }
}
