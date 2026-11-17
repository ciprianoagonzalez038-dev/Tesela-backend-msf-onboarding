package com.springboot.cloud.cagr.workflow.engine;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.engine.model.FlowTree;
import com.springboot.cloud.cagr.workflow.exception.FlowInactiveException;
import com.springboot.cloud.cagr.workflow.exception.FlowNotFoundException;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoArbolProjection;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;

/**
 * Resuelve la definicion de un flujo: su version publicada y el arbol
 * completo de nodos de una version concreta, ya ordenado en profundidad.
 */
@Service
public class FlowDefinitionService {

    private final WfNodoRepository wfNodoRepository;
    private final WfFlujoRepository wfFlujoRepository;
    private final WfFlujoVersionRepository wfFlujoVersionRepository;
    private final CatalogService catalogService;

    /**
     * Cachea el arbol de nodos ACTIVOS por id de version. ConcurrentHashMap simple: no hay
     * CacheManager configurado en el proyecto y no hace falta agregar uno para esto.
     *
     * <p><b>La premisa original de esta cache ("una version PUBLICADA es estructuralmente
     * inmutable, cachearla es siempre seguro") YA NO ES CIERTA</b> desde que el CRUD de nodos
     * ({@code NodoAdminService}, Prompt 2) permite aplicar cambios COSMETICOS directo sobre una
     * version PUBLICADA sin clonar (ver CLAUDE.md, "CRUD de nodos — clonado automatico"). Los
     * cambios ESTRUCTURALES siguen sin afectar esta cache directamente (siempre clonan a una
     * version nueva, nunca mutan las filas de la version publicada que ya esta cacheada).</p>
     *
     * <p><b>Dos mitigaciones combinadas, no una sola</b> (decision explicita, ver CLAUDE.md):
     * (1) {@link #invalidarCache(Long)} se llama tras CUALQUIER mutacion directa sobre una
     * version en {@code NodoAdminService} (ademas de {@code FlowPublicationService.publicar}) —
     * resuelve el caso comun: la replica que atendio la escritura deja de servir el valor viejo
     * de inmediato. (2) un TTL corto ({@code app.onboarding.cache-arboles-ttl-segundos},
     * configurable, default 60s) acota a un tiempo conocido y corto la ventana RESIDUAL en que
     * OTRAS replicas (esta cache es local a la instancia, no distribuida — ver CLAUDE.md,
     * "Cache de arboles... entre instancias" en BLOQUEANTES DE DESPLIEGUE) siguen sirviendo el
     * valor viejo tras una escritura que atendio una replica distinta. Se descarto invalidar via
     * un endpoint por replica resuelto contra Eureka: exigiria un cliente que itere el registro
     * en vez de resolver por nombre logico balanceado como el resto del ecosistema — la
     * "infraestructura nueva" que este prompt debia evitar.</p>
     */
    private final Map<Long, Entrada> cacheArboles = new ConcurrentHashMap<>();

    private final long ttlCacheArbolesMillis;

    private record Entrada(FlowTree arbol, long cargadoEnMillis) {
    }

    public FlowDefinitionService(
            WfNodoRepository wfNodoRepository,
            WfFlujoRepository wfFlujoRepository,
            WfFlujoVersionRepository wfFlujoVersionRepository,
            CatalogService catalogService,
            @Value("${app.onboarding.cache-arboles-ttl-segundos:60}") long ttlCacheArbolesSegundos) {
        this.wfNodoRepository = wfNodoRepository;
        this.wfFlujoRepository = wfFlujoRepository;
        this.wfFlujoVersionRepository = wfFlujoVersionRepository;
        this.catalogService = catalogService;
        this.ttlCacheArbolesMillis = ttlCacheArbolesSegundos * 1000;
    }

    public FlowTree cargarArbol(Long flujoVersionId) {
        Entrada vigente = cacheArboles.get(flujoVersionId);
        if (vigente != null && System.currentTimeMillis() - vigente.cargadoEnMillis() < ttlCacheArbolesMillis) {
            return vigente.arbol();
        }
        Entrada nueva = new Entrada(construirArbol(flujoVersionId), System.currentTimeMillis());
        cacheArboles.put(flujoVersionId, nueva);
        return nueva.arbol();
    }

    /** Invalida el arbol cacheado de una version (ej. tras publicarla, aunque estructuralmente no deberia cambiar). */
    public void invalidarCache(Long flujoVersionId) {
        cacheArboles.remove(flujoVersionId);
    }

    private FlowTree construirArbol(Long flujoVersionId) {
        // findArbolOrdenado solo aporta el ORDEN correcto en profundidad
        // (proyeccion de 10 de las 19 columnas de wf_nodo); las entidades
        // completas se cargan aparte y se reordenan segun esa proyeccion.
        // Ambas queries excluyen nodos inactivos (activo=0) -- un nodo
        // desactivado se trata como ausente del arbol logico, ver CLAUDE.md.
        List<WfNodoArbolProjection> orden = wfNodoRepository.findArbolOrdenado(flujoVersionId);
        List<WfNodo> todos = wfNodoRepository.findByFlujoVersionIdAndActivoTrueOrderByNivelAscOrdenAsc(flujoVersionId);
        Map<Long, WfNodo> porId = todos.stream().collect(Collectors.toMap(WfNodo::getId, n -> n));

        List<WfNodo> nodosOrdenados = orden.stream()
                .map(p -> porId.get(p.getId()))
                .filter(Objects::nonNull)
                .toList();

        List<WfNodo> pasos = nodosOrdenados.stream()
                .filter(n -> CatalogCodes.PASO.equals(catalogService.codigoPorId(n.getTipoNodoId())))
                .toList();

        Map<String, WfNodo> porCodigo = nodosOrdenados.stream()
                .collect(Collectors.toMap(WfNodo::getCodigo, n -> n));

        return new FlowTree(flujoVersionId, nodosOrdenados, pasos, porCodigo, porId);
    }

    /**
     * @throws FlowInactiveException si {@code wf_flujo.activo=false} -- chequeado ANTES de
     *         buscar la version PUBLICADA (si el flujo esta inactivo, no importa si tiene una).
     *         Unico llamador: {@code WorkflowEngine.crearInstancia} -- este metodo solo se usa
     *         para CREAR una instancia nueva; una instancia ya existente resuelve su version via
     *         {@code PrInstancia.flujoVersion} directo, nunca pasa por aca, asi que desactivar un
     *         flujo nunca afecta instancias en curso (ver CLAUDE.md, "wf_flujo.activo").
     */
    public WfFlujoVersion versionPublicada(String codigoFlujo) {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(codigoFlujo)
                .orElseThrow(() -> new FlowNotFoundException("No existe un flujo con codigo '" + codigoFlujo + "'"));
        if (!Boolean.TRUE.equals(flujo.getActivo())) {
            throw new FlowInactiveException("El flujo '" + codigoFlujo + "' esta desactivado: no se pueden crear instancias nuevas");
        }
        Long publicadaId = catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA);
        return wfFlujoVersionRepository.findByFlujoIdAndEstadoId(flujo.getId(), publicadaId)
                .orElseThrow(() -> new FlowNotFoundException(
                        "No hay ninguna version PUBLICADA para el flujo '" + codigoFlujo + "'"));
    }
}
