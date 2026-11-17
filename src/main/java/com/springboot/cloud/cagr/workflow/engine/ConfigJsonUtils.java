package com.springboot.cloud.cagr.workflow.engine;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Utilidades de comparacion estructural de JSON compartidas por {@code NodoCambioClasificador}
 * y {@code ConfigJsonCampoValidator}. Sin estado, sin Spring: instancia su propio {@link
 * ObjectMapper} porque solo hace parseo de lectura (nunca serializa una entidad), igual que
 * {@code FlowValidationService.parsearJsonSilencioso} hace con el inyectado -- aqui se evita la
 * inyeccion porque estas dos clases lo necesitan como utilidad estatica pura, facil de testear
 * sin contexto Spring.
 */
final class ConfigJsonUtils {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ConfigJsonUtils() {
    }

    static JsonNode parsearONulo(String json) {
        if (json == null) {
            return null;
        }
        try {
            return MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    /**
     * Aplana un {@link JsonNode} a un mapa {@code ruta con notacion de punto -> valor hoja}
     * (mismo formato que {@code wf_tipo_paso_campo.ruta_config}, ej. {@code ui.digitos}). Los
     * indices de array se incluyen como segmento numerico ({@code campo.0}) para que un cambio
     * dentro de un array tambien sea detectable, aunque ningun {@code ruta_config} declarado
     * hoy apunte dentro de un array.
     */
    static Map<String, JsonNode> aplanar(JsonNode node) {
        Map<String, JsonNode> hojas = new LinkedHashMap<>();
        aplanar(node, null, hojas);
        return hojas;
    }

    private static void aplanar(JsonNode node, String prefijo, Map<String, JsonNode> hojas) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> campos = node.fields();
            while (campos.hasNext()) {
                Map.Entry<String, JsonNode> campo = campos.next();
                String ruta = prefijo == null ? campo.getKey() : prefijo + "." + campo.getKey();
                aplanar(campo.getValue(), ruta, hojas);
            }
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                String ruta = (prefijo == null ? "" : prefijo) + "." + i;
                aplanar(node.get(i), ruta, hojas);
            }
        } else if (prefijo != null) {
            hojas.put(prefijo, node);
        }
    }
}
