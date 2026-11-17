package com.springboot.cloud.cagr.workflow.engine.action.handler;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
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

/**
 * Genera y envia (por ahora, solo loguea) el codigo OTP. {@code digitos}
 * y {@code vigenciaSegundos} vienen de {@code wf_nodo_accion.config_json}
 * (asi quedo sembrado: {@code {"canal":"SMS","digitos":6,"vigenciaSegundos":600}});
 * {@code cooldownSegundos} y {@code maxReenvios} vienen en cambio de
 * {@code wf_nodo.config_json.ui} (particularidad del seed — son datos
 * funcionales, no solo de presentacion, pero asi quedaron ubicados y no
 * es este el prompt para resembrar datos).
 */
@Component
public class OtpSendHandler implements StepActionHandler {

    private static final Logger log = LoggerFactory.getLogger(OtpSendHandler.class);
    private static final String PROPOSITO = "OTP";
    private static final int DIGITOS_DEFECTO = 6;
    private static final int VIGENCIA_DEFECTO_SEGUNDOS = 600;
    private static final int COOLDOWN_DEFECTO_SEGUNDOS = 60;
    private static final int MAX_REENVIOS_DEFECTO = 3;

    private final PrEventoTokenRepository prEventoTokenRepository;
    private final PrInstanciaRepository prInstanciaRepository;
    private final PrNodoInstanciaRepository prNodoInstanciaRepository;
    private final ObjectMapper objectMapper;
    private final Environment environment;

    public OtpSendHandler(
            PrEventoTokenRepository prEventoTokenRepository,
            PrInstanciaRepository prInstanciaRepository,
            PrNodoInstanciaRepository prNodoInstanciaRepository,
            ObjectMapper objectMapper,
            Environment environment) {
        this.prEventoTokenRepository = prEventoTokenRepository;
        this.prInstanciaRepository = prInstanciaRepository;
        this.prNodoInstanciaRepository = prNodoInstanciaRepository;
        this.objectMapper = objectMapper;
        this.environment = environment;
    }

    @Override
    public String handlerKey() {
        return "OTP_SEND";
    }

    @Override
    public ActionResult execute(ActionContext ctx) {
        JsonNode configAccion = ctx.configAccion();
        int digitos = configAccion != null ? configAccion.path("digitos").asInt(DIGITOS_DEFECTO) : DIGITOS_DEFECTO;
        int vigenciaSegundos = configAccion != null
                ? configAccion.path("vigenciaSegundos").asInt(VIGENCIA_DEFECTO_SEGUNDOS) : VIGENCIA_DEFECTO_SEGUNDOS;

        JsonNode nodoUiConfig = nodoUiConfig(ctx);
        int cooldownSegundos = nodoUiConfig != null
                ? nodoUiConfig.path("cooldownSegundos").asInt(COOLDOWN_DEFECTO_SEGUNDOS) : COOLDOWN_DEFECTO_SEGUNDOS;
        int maxReenvios = nodoUiConfig != null
                ? nodoUiConfig.path("maxReenvios").asInt(MAX_REENVIOS_DEFECTO) : MAX_REENVIOS_DEFECTO;

        List<PrEventoToken> previos = prEventoTokenRepository
                .findByNodoInstanciaIdAndPropositoOrderByCreadoEnDesc(ctx.nodoInstanciaId(), PROPOSITO);

        if (previos.size() >= maxReenvios) {
            return ActionResult.fallo(
                    "OTP_MAX_REENVIOS_SUPERADO",
                    "Se supero el maximo de " + maxReenvios + " reenvios de OTP para este paso");
        }
        if (!previos.isEmpty()) {
            LocalDateTime masReciente = previos.get(0).getCreadoEn();
            long transcurridos = masReciente != null ? Duration.between(masReciente, LocalDateTime.now()).getSeconds() : Long.MAX_VALUE;
            if (transcurridos < cooldownSegundos) {
                int restanteSegundos = (int) (cooldownSegundos - transcurridos);
                return ActionResult.fallo(
                        "OTP_COOLDOWN_ACTIVO",
                        "Debe esperar " + restanteSegundos + " segundos mas antes de reenviar el OTP",
                        restanteSegundos);
            }
        }

        JsonNode entrada = ctx.entradaResuelta();
        String destino = entrada != null && entrada.hasNonNull("destino") ? entrada.get("destino").asText() : null;
        String indicativo = entrada != null && entrada.hasNonNull("indicativo") ? entrada.get("indicativo").asText() : "";
        if (destino == null) {
            return ActionResult.fallo(
                    "OTP_DESTINO_NO_RESUELTO",
                    "mapeo_entrada del nodo '" + ctx.nodo().getCodigo() + "' no resolvio un 'destino'");
        }

        // Limpieza de semantica (ver CLAUDE.md, "Tokens de correo no se invalidan al reenviar"):
        // OtpVerifyHandler ya ignora estas filas (solo mira la mas reciente), asi que esto no
        // cambia ningun comportamiento — solo evita que consumido_en quede en NULL para siempre
        // en filas funcionalmente inutiles.
        LocalDateTime ahora = LocalDateTime.now();
        previos.stream()
                .filter(previo -> previo.getConsumidoEn() == null)
                .forEach(previo -> previo.setConsumidoEn(ahora));
        prEventoTokenRepository.saveAll(previos);

        String codigo = TokenHasher.generarCodigoNumerico(digitos);
        String codigoHash = TokenHasher.sha256Hex(codigo);

        PrEventoToken evento = new PrEventoToken();
        evento.setId(UUID.randomUUID().toString());
        evento.setInstancia(prInstanciaRepository.getReferenceById(ctx.instanciaId()));
        evento.setNodoInstancia(prNodoInstanciaRepository.getReferenceById(ctx.nodoInstanciaId()));
        evento.setTokenHash(codigoHash);
        evento.setProposito(PROPOSITO);
        evento.setExpiraEn(ahora.plusSeconds(vigenciaSegundos));
        prEventoTokenRepository.save(evento);

        // TODO: aqui va la llamada al servicio real de envio de SMS.
        //
        // SEGURIDAD: loguear el OTP en claro solo es aceptable en desarrollo. Debe eliminarse
        // antes de cualquier despliegue con datos reales. El ecosistema hoy solo declara los
        // perfiles "local"/"docker" (ninguno es literalmente "produccion" todavia) — se trata
        // "local" como el unico perfil de desarrollo puro y se condiciona el log a el.
        if (environment.matchesProfiles("local")) {
            log.info("OTP_SEND: destino='{}{}' codigo='{}' instancia='{}'", indicativo, destino, codigo, ctx.instanciaId());
        } else {
            log.info("OTP_SEND: codigo generado para destino='{}{}' instancia='{}' (no se loguea en claro fuera de 'local')",
                    indicativo, destino, ctx.instanciaId());
        }

        return ActionResult.exito();
    }

    private JsonNode nodoUiConfig(ActionContext ctx) {
        String configJson = ctx.nodo().getConfigJson();
        if (configJson == null) {
            return null;
        }
        try {
            return objectMapper.readTree(configJson).get("ui");
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON invalido en config_json del nodo '" + ctx.nodo().getCodigo() + "'", e);
        }
    }
}
