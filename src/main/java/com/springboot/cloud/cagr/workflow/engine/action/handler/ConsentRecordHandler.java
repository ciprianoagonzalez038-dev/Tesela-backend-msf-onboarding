package com.springboot.cloud.cagr.workflow.engine.action.handler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.workflow.domain.PrConsentimiento;
import com.springboot.cloud.cagr.workflow.domain.PrInstancia;
import com.springboot.cloud.cagr.workflow.engine.action.ActionContext;
import com.springboot.cloud.cagr.workflow.engine.action.ActionResult;
import com.springboot.cloud.cagr.workflow.engine.action.StepActionHandler;
import com.springboot.cloud.cagr.workflow.repository.PrConsentimientoRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;

/**
 * Registra evidencia de autorizacion (Ley 1581) leyendo
 * {@code wf_nodo.config_json.consentimiento} (finalidadCodigo,
 * textoVersion, obligatorio) y el campo {@code otorgado} de la salida
 * del paso.
 */
@Component
public class ConsentRecordHandler implements StepActionHandler {

    private static final Logger log = LoggerFactory.getLogger(ConsentRecordHandler.class);

    private final PrConsentimientoRepository prConsentimientoRepository;
    private final PrInstanciaRepository prInstanciaRepository;
    private final PrNodoInstanciaRepository prNodoInstanciaRepository;
    private final ObjectMapper objectMapper;

    public ConsentRecordHandler(
            PrConsentimientoRepository prConsentimientoRepository,
            PrInstanciaRepository prInstanciaRepository,
            PrNodoInstanciaRepository prNodoInstanciaRepository,
            ObjectMapper objectMapper) {
        this.prConsentimientoRepository = prConsentimientoRepository;
        this.prInstanciaRepository = prInstanciaRepository;
        this.prNodoInstanciaRepository = prNodoInstanciaRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    public String handlerKey() {
        return "CONSENT_RECORD";
    }

    @Override
    public ActionResult execute(ActionContext ctx) {
        JsonNode consentimientoConfig = parseJson(ctx.nodo().getConfigJson()).get("consentimiento");
        if (consentimientoConfig == null) {
            throw new IllegalStateException(
                    "El nodo '" + ctx.nodo().getCodigo() + "' tiene una accion CONSENT_RECORD pero no declara "
                            + "config_json.consentimiento");
        }
        String finalidadCodigo = consentimientoConfig.path("finalidadCodigo").asText(null);
        String textoVersion = consentimientoConfig.path("textoVersion").asText(null);
        boolean obligatorio = consentimientoConfig.path("obligatorio").asBoolean(false);

        boolean otorgado = ctx.salidaPaso() != null && ctx.salidaPaso().path("otorgado").asBoolean(false);

        if (obligatorio && !otorgado) {
            log.info("CONSENT_RECORD: consentimiento '{}' obligatorio y NO otorgado — instancia '{}'",
                    finalidadCodigo, ctx.instanciaId());
            return ActionResult.fallo(
                    "CONSENTIMIENTO_OBLIGATORIO_NO_OTORGADO",
                    "El consentimiento '" + finalidadCodigo + "' es obligatorio y no fue otorgado");
        }

        PrInstancia instancia = prInstanciaRepository.getReferenceById(ctx.instanciaId());

        PrConsentimiento consentimiento = new PrConsentimiento();
        consentimiento.setInstancia(instancia);
        consentimiento.setNodoInstancia(prNodoInstanciaRepository.getReferenceById(ctx.nodoInstanciaId()));
        consentimiento.setFinalidadCodigo(finalidadCodigo);
        consentimiento.setOtorgado(otorgado);
        consentimiento.setTextoVersion(textoVersion);
        // TODO: leer el texto legal real de un repositorio de textos versionados y calcular su
        // hash sobre el contenido completo. Mientras ese repositorio no exista, se usa el hash
        // del propio identificador de version como placeholder verificable.
        consentimiento.setTextoHash(TokenHasher.sha256Hex(textoVersion));
        consentimiento.setIp(instancia.getIp());
        consentimiento.setUserAgent(instancia.getUserAgent());
        prConsentimientoRepository.save(consentimiento);

        log.info("CONSENT_RECORD: consentimiento '{}' otorgado={} registrado para instancia '{}'",
                finalidadCodigo, otorgado, ctx.instanciaId());
        return ActionResult.exito();
    }

    private JsonNode parseJson(String json) {
        if (json == null) {
            throw new IllegalStateException("El nodo no tiene config_json");
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON invalido en config_json: " + json, e);
        }
    }
}
