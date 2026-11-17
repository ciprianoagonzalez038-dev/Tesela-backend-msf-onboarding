package com.springboot.cloud.cagr.workflow.consolidation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;

/**
 * Ensambla el documento JSON de una instancia fusionando la salida vigente
 * (mayor {@code secuencia}) de cada nodo {@code COMPLETADO} cuyo
 * {@code config_json} declare {@code target_path} en la forma simple
 * {@code $.<clave>}. Genérico: no conoce ningún proceso concreto (ni
 * "onboarding", ni ningún otro).
 *
 * <p>Reimplementa el mismo algoritmo que {@code WorkflowEngine.contextoFusionado}
 * (privado, usado internamente para resolver {@code mapeo_entrada} durante el
 * despacho de acciones) — duplicado deliberadamente aquí, no reutilizado, para
 * que la consolidación pueda reensamblar el payload de forma independiente
 * (ej. el reintento administrativo, que no pasa por
 * {@code WorkflowEngine.ejecutarAcciones} y no tiene ningún
 * {@code ActionContext} disponible). Ver CLAUDE.md, sección "Consolidación",
 * para la discusión completa de este trade-off.</p>
 */
@Component
public class PayloadAssembler {

    private static final Logger log = LoggerFactory.getLogger(PayloadAssembler.class);

    private final PrNodoInstanciaRepository prNodoInstanciaRepository;
    private final CatalogService catalogService;
    private final ObjectMapper objectMapper;

    public PayloadAssembler(
            PrNodoInstanciaRepository prNodoInstanciaRepository,
            CatalogService catalogService,
            ObjectMapper objectMapper) {
        this.prNodoInstanciaRepository = prNodoInstanciaRepository;
        this.catalogService = catalogService;
        this.objectMapper = objectMapper;
    }

    public JsonNode ensamblar(String instanciaId) {
        ObjectNode documento = objectMapper.createObjectNode();
        Long completadoId = catalogService.idPorCodigo(CatalogCodes.ESTADOS_NODO_INSTANCIA, CatalogCodes.COMPLETADO);

        for (PrNodoInstancia vigente : vigentesPorNodo(instanciaId).values()) {
            if (!completadoId.equals(vigente.getEstadoId()) || vigente.getSalidaJson() == null) {
                continue;
            }
            WfNodo nodo = vigente.getNodo();
            JsonNode config = parseJson(nodo.getConfigJson());
            JsonNode targetPathNode = config.get("target_path");
            if (targetPathNode == null || !targetPathNode.isTextual()) {
                continue;
            }
            String clave = claveSimpleDeTargetPath(targetPathNode.asText());
            if (clave == null) {
                log.warn(
                        "target_path '{}' del nodo '{}' no es de la forma simple $.<clave>; se ignora al ensamblar "
                                + "el payload consolidado",
                        targetPathNode.asText(), nodo.getCodigo());
                continue;
            }
            documento.set(clave, parseJson(vigente.getSalidaJson()));
        }
        return documento;
    }

    /** Filas vigentes de pr_nodo_instancia de una instancia: la de mayor secuencia por nodo. */
    private Map<Long, PrNodoInstancia> vigentesPorNodo(String instanciaId) {
        List<PrNodoInstancia> todas = prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId);
        Map<Long, PrNodoInstancia> vigentes = new LinkedHashMap<>();
        for (PrNodoInstancia fila : todas) {
            Long nodoId = fila.getNodo().getId();
            PrNodoInstancia actual = vigentes.get(nodoId);
            if (actual == null || fila.getSecuencia() > actual.getSecuencia()) {
                vigentes.put(nodoId, fila);
            }
        }
        return vigentes;
    }

    private String claveSimpleDeTargetPath(String targetPath) {
        if (targetPath == null || !targetPath.startsWith("$.")) {
            return null;
        }
        String resto = targetPath.substring(2);
        if (resto.isEmpty() || resto.contains(".") || resto.contains("[")) {
            return null;
        }
        return resto;
    }

    private JsonNode parseJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo parsear JSON almacenado: " + json, e);
        }
    }
}
