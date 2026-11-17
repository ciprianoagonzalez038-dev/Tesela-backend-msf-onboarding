package com.springboot.cloud.cagr.workflow.engine;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.domain.WfNodoAccion;
import com.springboot.cloud.cagr.workflow.domain.WfTipoAccionCampo;
import com.springboot.cloud.cagr.workflow.domain.WfTipoPasoCampo;
import com.springboot.cloud.cagr.workflow.repository.WfTipoAccionCampoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfTipoAccionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfTipoPasoCampoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfTipoPasoRepository;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ActualizarAccionRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ActualizarNodoRequest;

/**
 * Decide si una edicion de nodo ({@code ActualizarNodoRequest}) o de accion ({@code
 * ActualizarAccionRequest}) es COSMETICA (se aplica directo, sin importar el estado de la
 * version) o ESTRUCTURAL (fuerza clonado si la version no esta en BORRADOR -- ver CLAUDE.md,
 * "CRUD de nodos — clasificador" y "CRUD de acciones").
 *
 * <p>Criterio unificador (el mismo en ambos casos): "¿este cambio puede alterar el
 * comportamiento de ejecucion de una instancia YA EN CURSO?". Para nodos: {@code nombre} y los
 * valores de {@code config_json} en rutas DECLARADAS por {@code wf_tipo_paso_campo.ruta_config}
 * son cosmeticos (solo afectan que se le muestra al usuario, el motor nunca los interpreta para
 * decidir flujo). Todo lo demas -- {@code obligatorio}, {@code asincrono}, {@code renderKey},
 * {@code timeoutSegundos}, {@code schemaEntrada}, y cualquier valor de {@code config_json} en una
 * ruta NO declarada (ej. {@code target_path}/{@code mapeo_entrada}/{@code claves_identidad}, que
 * son wiring real, ver R21) -- es estructural. Para acciones: mismo criterio contra {@code
 * wf_tipo_accion_campo.ruta_config} (ver {@link #esCambioAccionCosmetico}), {@code bloqueante}
 * siempre estructural. Crear, mover, (re)activar y reordenar nodos, y crear/(des)activar
 * acciones, nunca pasan por este clasificador: son siempre estructurales por construccion (ver
 * CLAUDE.md).</p>
 *
 * <p><b>Los estados (`estadoEntradaId`/`estadoResultanteId`) ya NO forman parte de esta
 * comparacion para un nodo PASO</b> -- desde que se movieron al catalogo de tipos, el request de
 * un PASO siempre los manda {@code null} (se resuelven internamente desde {@code renderKey}, ver
 * {@code NodoAdminService.aplicarTipoPaso}); comparar el valor CONGELADO del nodo contra un
 * request que siempre es {@code null} clasificaria cualquier edicion de un PASO como estructural,
 * aunque nada relevante haya cambiado. Siguen siendo parte de la comparacion para GRUPO/SUBFLUJO
 * (sin {@code renderKey}), donde el request sigue siendo la fuente real de esos campos.</p>
 */
@Component
public class NodoCambioClasificador {

    private final WfTipoPasoRepository wfTipoPasoRepository;
    private final WfTipoPasoCampoRepository wfTipoPasoCampoRepository;
    private final WfTipoAccionRepository wfTipoAccionRepository;
    private final WfTipoAccionCampoRepository wfTipoAccionCampoRepository;

    public NodoCambioClasificador(
            WfTipoPasoRepository wfTipoPasoRepository,
            WfTipoPasoCampoRepository wfTipoPasoCampoRepository,
            WfTipoAccionRepository wfTipoAccionRepository,
            WfTipoAccionCampoRepository wfTipoAccionCampoRepository) {
        this.wfTipoPasoRepository = wfTipoPasoRepository;
        this.wfTipoPasoCampoRepository = wfTipoPasoCampoRepository;
        this.wfTipoAccionRepository = wfTipoAccionRepository;
        this.wfTipoAccionCampoRepository = wfTipoAccionCampoRepository;
    }

    public boolean esCambioCosmetico(WfNodo actual, ActualizarNodoRequest request) {
        // Un nodo PASO (siempre con renderKey) ya NO recibe estadoEntradaId/estadoResultanteId
        // del request -- los define el tipo, resueltos al aplicar renderKey (ver
        // NodoAdminService.aplicarTipoPaso). Comparar actual contra request para un PASO
        // compararia un valor congelado no nulo contra un request que siempre manda null,
        // reportando "estructural" en CADA edicion aunque nada haya cambiado -- por eso esta
        // comparacion queda restringida a GRUPO/SUBFLUJO (sin renderKey), donde el request SI
        // sigue siendo la fuente. Si el renderKey de un PASO cambia, esa comparacion (la de
        // abajo) ya clasifica el cambio como estructural por su cuenta.
        boolean esPaso = actual.getRenderKey() != null;
        if (!Objects.equals(actual.getObligatorio(), request.obligatorio())
                || !Objects.equals(actual.getAsincrono(), request.asincrono())
                || !Objects.equals(actual.getRenderKey(), request.renderKey())
                || (!esPaso && !Objects.equals(actual.getEstadoEntradaId(), request.estadoEntradaId()))
                || (!esPaso && !Objects.equals(actual.getEstadoResultanteId(), request.estadoResultanteId()))
                || !Objects.equals(actual.getTimeoutSegundos(), request.timeoutSegundos())
                || !Objects.equals(ConfigJsonUtils.parsearONulo(actual.getSchemaEntrada()), normalizarNulo(request.schemaEntrada()))) {
            return false;
        }
        return soloRutasCosmeticas(actual, request.configJson());
    }

    /**
     * {@code true} si TODAS las rutas que difieren entre el {@code config_json} actual y el
     * nuevo estan declaradas como campo de {@code wf_tipo_paso_campo} para el {@code
     * renderKey} del nodo. Un nodo sin {@code renderKey} (GRUPO/SUBFLUJO) no tiene campos
     * declarados nunca -- cualquier cambio en su {@code config_json} es estructural por
     * defecto (no hay como saber que es "solo decorativo").
     */
    private boolean soloRutasCosmeticas(WfNodo actual, JsonNode configJsonNuevo) {
        if (Objects.equals(actual.getConfigJson(), textoDe(configJsonNuevo))) {
            return true;
        }
        if (actual.getRenderKey() == null) {
            return false;
        }

        Set<String> rutasDeclaradas = wfTipoPasoRepository.findByRenderKey(actual.getRenderKey())
                .map(tipo -> wfTipoPasoCampoRepository.findByTipoPasoIdOrderByOrdenAsc(tipo.getId()).stream()
                        .map(WfTipoPasoCampo::getRutaConfig)
                        .collect(Collectors.toSet()))
                .orElse(Set.of());

        return rutasDeclaradas.containsAll(rutasCambiadas(actual.getConfigJson(), configJsonNuevo));
    }

    /**
     * Edicion de {@code wf_nodo_accion.configJson} -- mismo mecanismo que
     * {@link #soloRutasCosmeticas}, pero contra {@code wf_tipo_accion_campo} del
     * {@code handlerKey} de la accion en vez de {@code wf_tipo_paso_campo} del {@code renderKey}
     * del nodo. Toda accion tiene {@code handlerKey} (a diferencia de un nodo, que puede no
     * tener {@code renderKey} si es GRUPO/SUBFLUJO) -- pero una accion cuyo tipo no declara
     * NINGUN campo (ej. {@code IDENTITY_KEYS_INDEX}/{@code CONSENT_RECORD}/{@code
     * PROCESS_CONSOLIDATE} en el seed, todas con {@code config_json=NULL}) tampoco tiene rutas
     * declaradas -- cualquier cambio en su {@code config_json} es estructural por defecto, igual
     * que un nodo sin {@code renderKey}.
     */
    public boolean esCambioAccionCosmetico(WfNodoAccion actual, ActualizarAccionRequest request) {
        if (!Objects.equals(actual.getBloqueante(), request.bloqueante())) {
            return false;
        }
        if (Objects.equals(actual.getConfigJson(), textoDe(request.configJson()))) {
            return true;
        }

        Set<String> rutasDeclaradas = wfTipoAccionRepository.findByHandlerKey(actual.getHandlerKey())
                .map(tipo -> wfTipoAccionCampoRepository.findByTipoAccionIdOrderByOrdenAsc(tipo.getId()).stream()
                        .map(WfTipoAccionCampo::getRutaConfig)
                        .collect(Collectors.toSet()))
                .orElse(Set.of());

        return rutasDeclaradas.containsAll(rutasCambiadas(actual.getConfigJson(), request.configJson()));
    }

    /** Rutas aplanadas cuyo valor difiere (o que se agregaron/quitaron) entre el texto actual y el nuevo {@link JsonNode}. */
    private Set<String> rutasCambiadas(String actualTexto, JsonNode nuevo) {
        Map<String, JsonNode> hojasActual = ConfigJsonUtils.aplanar(ConfigJsonUtils.parsearONulo(actualTexto));
        Map<String, JsonNode> hojasNuevo = ConfigJsonUtils.aplanar(nuevo);

        Set<String> rutasCambiadas = new HashSet<>();
        Iterator<Map.Entry<String, JsonNode>> it = hojasActual.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            if (!Objects.equals(e.getValue(), hojasNuevo.get(e.getKey()))) {
                rutasCambiadas.add(e.getKey());
            }
        }
        for (String ruta : hojasNuevo.keySet()) {
            if (!hojasActual.containsKey(ruta)) {
                rutasCambiadas.add(ruta);
            }
        }
        return rutasCambiadas;
    }

    private String textoDe(JsonNode node) {
        return node == null || node.isNull() ? null : node.toString();
    }

    /**
     * Jackson deserializa un {@code null} JSON en un campo tipado {@link JsonNode} como {@code
     * NullNode.instance}, NO como {@code null} de Java -- sin esto, comparar contra el resultado
     * de {@code ConfigJsonUtils.parsearONulo} (que si devuelve {@code null} de Java) siempre daria
     * "estructural" para cualquier nodo sin {@code schemaEntrada}, aunque el request tampoco
     * mande ninguno.
     */
    private JsonNode normalizarNulo(JsonNode node) {
        return node == null || node.isNull() ? null : node;
    }
}
