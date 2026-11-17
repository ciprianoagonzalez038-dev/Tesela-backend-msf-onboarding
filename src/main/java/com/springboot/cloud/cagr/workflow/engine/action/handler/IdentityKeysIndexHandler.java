package com.springboot.cloud.cagr.workflow.engine.action.handler;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.PathNotFoundException;
import com.springboot.cloud.cagr.workflow.domain.PrInstancia;
import com.springboot.cloud.cagr.workflow.domain.PrInstanciaClave;
import com.springboot.cloud.cagr.workflow.engine.InstanceRestartService;
import com.springboot.cloud.cagr.workflow.engine.action.ActionContext;
import com.springboot.cloud.cagr.workflow.engine.action.ActionResult;
import com.springboot.cloud.cagr.workflow.engine.action.StepActionHandler;
import com.springboot.cloud.cagr.workflow.engine.model.ReinicioResultado;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaClaveRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;

/**
 * Materializa {@code pr_instancia_clave} a partir de
 * {@code wf_nodo.config_json.claves_identidad} (pares {@code tipo}/{@code path})
 * evaluados contra la salida DEL PROPIO nodo (sin fusionar — sus rutas en
 * el seed son relativas, ej. {@code $.correo}).
 *
 * <p>Esta logica vivia antes dentro de {@code WorkflowEngine} (se
 * ejecutaba automaticamente tras CUALQUIER paso completado, sin importar
 * si tenia o no una accion configurada). Se movio aqui porque es logica
 * de configuracion de un dominio concreto (que campos cuentan como
 * "clave de identidad"), no del nucleo agnostico del motor: ahora solo
 * ocurre para los nodos que declaran explicitamente una accion
 * {@code IDENTITY_KEYS_INDEX} activa, igual que cualquier otro handler.</p>
 */
@Component
public class IdentityKeysIndexHandler implements StepActionHandler {

    private static final Logger log = LoggerFactory.getLogger(IdentityKeysIndexHandler.class);

    private final PrInstanciaClaveRepository prInstanciaClaveRepository;
    private final PrInstanciaRepository prInstanciaRepository;
    private final InstanceRestartService instanceRestartService;
    private final ObjectMapper objectMapper;

    public IdentityKeysIndexHandler(
            PrInstanciaClaveRepository prInstanciaClaveRepository,
            PrInstanciaRepository prInstanciaRepository,
            InstanceRestartService instanceRestartService,
            ObjectMapper objectMapper) {
        this.prInstanciaClaveRepository = prInstanciaClaveRepository;
        this.prInstanciaRepository = prInstanciaRepository;
        this.instanceRestartService = instanceRestartService;
        this.objectMapper = objectMapper;
    }

    @Override
    public String handlerKey() {
        return "IDENTITY_KEYS_INDEX";
    }

    @Override
    public ActionResult execute(ActionContext ctx) {
        JsonNode config = parseJson(ctx.nodo().getConfigJson());
        JsonNode clavesIdentidad = config.get("claves_identidad");
        if (clavesIdentidad == null || !clavesIdentidad.isArray()) {
            log.info(
                    "Nodo '{}' no declara claves_identidad en config_json; nada que indexar (instancia '{}')",
                    ctx.nodo().getCodigo(), ctx.instanciaId());
            return ActionResult.exito();
        }

        PrInstancia instancia = prInstanciaRepository.getReferenceById(ctx.instanciaId());
        Map<String, String> clavesEvaluadas = new HashMap<>();
        for (JsonNode claveDecl : clavesIdentidad) {
            String tipo = claveDecl.path("tipo").asText(null);
            String ruta = claveDecl.path("path").asText(null);
            if (tipo == null || ruta == null) {
                log.warn(
                        "claves_identidad del nodo '{}' tiene una entrada sin 'tipo' o 'path'; se omite",
                        ctx.nodo().getCodigo());
                continue;
            }

            JsonNode valorNode = evaluarJsonPath(ctx.salidaPaso(), ruta);
            if (valorNode == null || valorNode.isNull()) {
                log.warn(
                        "claves_identidad: la ruta '{}' (tipo {}) del nodo '{}' no resolvio ningun valor",
                        ruta, tipo, ctx.nodo().getCodigo());
                continue;
            }

            String valorNormalizado = normalizar(tipo, valorNode.asText());
            clavesEvaluadas.put(tipo, valorNormalizado);

            if (prInstanciaClaveRepository.existsByInstanciaIdAndClaveTipo(ctx.instanciaId(), tipo)) {
                log.info("Clave de identidad '{}' ya registrada para instancia '{}'; se omite", tipo, ctx.instanciaId());
                continue;
            }

            PrInstanciaClave clave = new PrInstanciaClave();
            clave.setInstancia(instancia);
            clave.setClaveTipo(tipo);
            clave.setClaveValor(valorNormalizado);
            prInstanciaClaveRepository.save(clave);
            log.info("Clave de identidad '{}' registrada para instancia '{}'", tipo, ctx.instanciaId());
        }

        // Punto natural para detectar reinicio de proceso: las claves ya estan normalizadas e
        // indexadas (nuevas o preexistentes), justo lo que InstanceRestartService necesita.
        ReinicioResultado reinicio = instanceRestartService.detectarYReemplazar(ctx.instanciaId(), clavesEvaluadas);
        if (reinicio.instanciasReemplazadas() > 0) {
            log.info(
                    "Instancia '{}' reemplazo {} instancia(s) previa(s) por reinicio de proceso (enlazada a '{}')",
                    ctx.instanciaId(), reinicio.instanciasReemplazadas(), reinicio.instanciaVinculadaId());
        }

        return ActionResult.exito();
    }

    private String normalizar(String tipo, String valor) {
        if (valor == null) {
            return null;
        }
        return switch (tipo) {
            case "CORREO" -> valor.trim().toLowerCase(Locale.ROOT);
            case "TELEFONO" -> valor.replaceAll("[^0-9]", "");
            default -> valor.trim();
        };
    }

    private JsonNode evaluarJsonPath(JsonNode documento, String expresion) {
        try {
            String json = objectMapper.writeValueAsString(documento);
            Object valor = JsonPath.read(json, expresion);
            return objectMapper.valueToTree(valor);
        } catch (PathNotFoundException e) {
            return null;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar la salida para evaluar JsonPath '" + expresion + "'", e);
        }
    }

    private JsonNode parseJson(String json) {
        if (json == null) {
            return NullNode.getInstance();
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON invalido almacenado en base de datos: " + json, e);
        }
    }
}
