package com.springboot.cloud.cagr.workflow.engine;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.domain.WfNodoAccion;
import com.springboot.cloud.cagr.workflow.domain.WfTransicion;
import com.springboot.cloud.cagr.workflow.engine.model.PublicacionResultado;
import com.springboot.cloud.cagr.workflow.engine.validation.FlowValidationService;
import com.springboot.cloud.cagr.workflow.engine.validation.ValidationReport;
import com.springboot.cloud.cagr.workflow.exception.FlowNotFoundException;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoAccionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfTransicionRepository;

/**
 * Revisa, publica y clona versiones de flujo. La publicacion NUNCA se
 * ejecuta si {@link FlowValidationService} reporta algun {@code ERROR}.
 */
@Service
public class FlowPublicationService {

    private static final Logger log = LoggerFactory.getLogger(FlowPublicationService.class);

    private final WfFlujoVersionRepository wfFlujoVersionRepository;
    private final WfNodoRepository wfNodoRepository;
    private final WfNodoAccionRepository wfNodoAccionRepository;
    private final WfTransicionRepository wfTransicionRepository;
    private final CatalogService catalogService;
    private final FlowValidationService flowValidationService;
    private final FlowDefinitionService flowDefinitionService;

    public FlowPublicationService(
            WfFlujoVersionRepository wfFlujoVersionRepository,
            WfNodoRepository wfNodoRepository,
            WfNodoAccionRepository wfNodoAccionRepository,
            WfTransicionRepository wfTransicionRepository,
            CatalogService catalogService,
            FlowValidationService flowValidationService,
            FlowDefinitionService flowDefinitionService) {
        this.wfFlujoVersionRepository = wfFlujoVersionRepository;
        this.wfNodoRepository = wfNodoRepository;
        this.wfNodoAccionRepository = wfNodoAccionRepository;
        this.wfTransicionRepository = wfTransicionRepository;
        this.catalogService = catalogService;
        this.flowValidationService = flowValidationService;
        this.flowDefinitionService = flowDefinitionService;
    }

    /** Solo valida, no publica. Permite revisar antes de decidir. */
    public ValidationReport validar(Long flujoVersionId) {
        return flowValidationService.validarParaPublicacion(flujoVersionId);
    }

    @Transactional
    public PublicacionResultado publicar(Long flujoVersionId, String usuario) {
        WfFlujoVersion version = wfFlujoVersionRepository.findById(flujoVersionId)
                .orElseThrow(() -> new FlowNotFoundException("No existe wf_flujo_version con id " + flujoVersionId));

        String estadoActual = catalogService.codigoPorId(version.getEstadoId());
        if (!CatalogCodes.BORRADOR.equals(estadoActual)) {
            log.warn("Publicacion rechazada: la version {} esta en estado '{}', no BORRADOR", flujoVersionId, estadoActual);
            return PublicacionResultado.rechazadaPorEstado(flujoVersionId, estadoActual);
        }

        ValidationReport reporte = flowValidationService.validarParaPublicacion(flujoVersionId);
        if (reporte.tieneErrores()) {
            log.warn("Publicacion rechazada: la version {} tiene {} error(es) de validacion",
                    flujoVersionId, reporte.errores().size());
            return PublicacionResultado.rechazadaPorValidacion(flujoVersionId, reporte, estadoActual);
        }

        Long publicadaId = catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA);
        Long retiradaId = catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.RETIRADA);
        Long retiradaRootId = catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION);

        wfFlujoVersionRepository.findByFlujoIdAndEstadoId(version.getFlujo().getId(), publicadaId)
                .ifPresent(anterior -> {
                    anterior.setEstadoId(retiradaId);
                    anterior.setEstadoRootId(retiradaRootId);
                    wfFlujoVersionRepository.save(anterior);
                    log.info("wf_flujo_version {} (v{}) pasa a RETIRADA al publicar la {}",
                            anterior.getId(), anterior.getVersion(), flujoVersionId);
                });

        version.setEstadoId(publicadaId);
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        version.setPublicadoEn(LocalDateTime.now());
        version.setPublicadoPor(usuario);
        wfFlujoVersionRepository.save(version);

        flowDefinitionService.invalidarCache(flujoVersionId);

        log.info("wf_flujo_version {} publicada por '{}'", flujoVersionId, usuario);
        return PublicacionResultado.publicada(flujoVersionId, CatalogCodes.PUBLICADA);
    }

    @Transactional
    public WfFlujoVersion clonarVersion(Long flujoVersionOrigenId, String usuario, String notasCambio) {
        WfFlujoVersion origen = wfFlujoVersionRepository.findById(flujoVersionOrigenId)
                .orElseThrow(() -> new FlowNotFoundException("No existe wf_flujo_version con id " + flujoVersionOrigenId));
        WfFlujo flujo = origen.getFlujo();

        int nuevaVersionNumero = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId())
                .map(WfFlujoVersion::getVersion)
                .orElse(0) + 1;

        WfFlujoVersion nueva = nuevaVersionBorrador(flujo, nuevaVersionNumero, usuario, notasCambio);
        int[] conteo = copiarArbol(flujoVersionOrigenId, nueva);

        log.info(
                "wf_flujo_version {} (v{}) clonada desde la {} (v{}) por '{}': {} nodos, {} acciones, {} transiciones",
                nueva.getId(), nueva.getVersion(), flujoVersionOrigenId, origen.getVersion(), usuario,
                conteo[0], conteo[1], conteo[2]);

        return nueva;
    }

    /**
     * Crea la version 1 BORRADOR de un {@code wf_flujo} recien creado, SIN copiar ningun nodo --
     * usada por {@code FlujoAdminService.crear} (el nodo raiz lo inserta ese orquestador directo,
     * fuera de {@code WfNodoArbolService} a proposito: ese servicio exige siempre un
     * {@code codigoPadre}, ver CLAUDE.md "API administrativa de flujos").
     */
    @Transactional
    public WfFlujoVersion crearVersionInicial(WfFlujo flujo, String usuario, String notasCambio) {
        return nuevaVersionBorrador(flujo, 1, usuario, notasCambio);
    }

    /**
     * Crea la version 1 BORRADOR de un {@code wf_flujo} recien creado, copiando el arbol
     * completo (nodos/acciones/transiciones) de {@code flujoVersionOrigenId} -- usada por
     * {@code FlujoAdminService.duplicar}. Mismo mecanismo de copia que {@link #clonarVersion},
     * factorizado en {@link #copiarArbol}: la unica diferencia es que la version destino
     * pertenece a un {@code wf_flujo} DISTINTO del origen (clonarVersion siempre reusa
     * {@code origen.getFlujo()}).
     */
    @Transactional
    public WfFlujoVersion crearVersionInicialCopiando(
            WfFlujo flujoDestino, Long flujoVersionOrigenId, String usuario, String notasCambio) {
        if (!wfFlujoVersionRepository.existsById(flujoVersionOrigenId)) {
            throw new FlowNotFoundException("No existe wf_flujo_version con id " + flujoVersionOrigenId);
        }
        WfFlujoVersion nueva = nuevaVersionBorrador(flujoDestino, 1, usuario, notasCambio);
        int[] conteo = copiarArbol(flujoVersionOrigenId, nueva);

        log.info(
                "wf_flujo_version {} (v1) creada para el flujo '{}' copiando el arbol de la version {} por '{}': "
                        + "{} nodos, {} acciones, {} transiciones",
                nueva.getId(), flujoDestino.getCodigo(), flujoVersionOrigenId, usuario, conteo[0], conteo[1], conteo[2]);

        return nueva;
    }

    private WfFlujoVersion nuevaVersionBorrador(WfFlujo flujo, int numeroVersion, String usuario, String notasCambio) {
        WfFlujoVersion nueva = new WfFlujoVersion();
        nueva.setFlujo(flujo);
        nueva.setVersion(numeroVersion);
        nueva.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.BORRADOR));
        nueva.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        nueva.setNotasCambio(notasCambio);
        nueva.setCreadoPor(usuario);
        return wfFlujoVersionRepository.save(nueva);
    }

    /**
     * Copia nodos, acciones y transiciones de {@code flujoVersionOrigenId} a {@code destino} --
     * extraido de {@code clonarVersion} (Prompt 2 del CRUD de nodos) para reusarlo tambien en
     * {@link #crearVersionInicialCopiando} (duplicar un proceso, Prioridad 3 de la API
     * administrativa): la logica es identica en ambos casos, solo cambia si {@code destino}
     * pertenece al MISMO {@code wf_flujo} que el origen (clonar) o a uno DISTINTO (duplicar) --
     * una diferencia que ya vive enteramente en como el llamador construye {@code destino}, no
     * en esta copia. Copy-paste exacto de la logica que ya cubren los tests de
     * {@code clonarVersion}, sin cambiar una linea.
     *
     * @return {@code {nodos, acciones, transiciones}} copiados, para logging del llamador.
     */
    private int[] copiarArbol(Long flujoVersionOrigenId, WfFlujoVersion destino) {
        List<WfNodo> nodosOrigen = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(flujoVersionOrigenId);

        // Fase 1: insertar todos los nodos con padre NULL, guardando la correspondencia id viejo -> entidad nueva.
        Map<Long, WfNodo> nuevoPorIdViejo = new LinkedHashMap<>();
        for (WfNodo viejo : nodosOrigen) {
            WfNodo copia = new WfNodo();
            copia.setFlujoVersion(destino);
            copia.setNodoPadre(null);
            copia.setCodigo(viejo.getCodigo());
            copia.setTipoNodoId(viejo.getTipoNodoId());
            copia.setTipoNodoRootId(viejo.getTipoNodoRootId());
            copia.setNombre(viejo.getNombre());
            copia.setOrden(viejo.getOrden());
            copia.setRuta(viejo.getRuta());
            copia.setNivel(viejo.getNivel());
            copia.setObligatorio(viejo.getObligatorio());
            copia.setAsincrono(viejo.getAsincrono());
            copia.setRenderKey(viejo.getRenderKey());
            copia.setEstadoEntradaId(viejo.getEstadoEntradaId());
            copia.setEstadoResultanteId(viejo.getEstadoResultanteId());
            // subflujo_version_id apunta a OTRO flujo (relacion externa) — no se remapea, se copia tal cual.
            copia.setSubflujoVersion(viejo.getSubflujoVersion());
            copia.setTimeoutSegundos(viejo.getTimeoutSegundos());
            copia.setConfigJson(viejo.getConfigJson());
            copia.setSchemaEntrada(viejo.getSchemaEntrada());
            copia.setSchemaSalida(viejo.getSchemaSalida());
            // Se copia TAL CUAL, sin filtrar -- un clon debe preservar tambien los nodos
            // desactivados: filtrar convertiria un soft-delete en hard-delete en cuanto alguien
            // clone la version (ver CLAUDE.md, "CRUD de nodos").
            copia.setActivo(viejo.getActivo());
            WfNodo guardado = wfNodoRepository.save(copia);
            nuevoPorIdViejo.put(viejo.getId(), guardado);
        }

        // Fase 2: resolver nodo_padre_id con el mapa. Si se hiciera en la fase 1, el arbol nuevo
        // apuntaria a nodos de la version origen, no a los recien creados.
        for (WfNodo viejo : nodosOrigen) {
            if (viejo.getNodoPadre() != null) {
                WfNodo copiaActual = nuevoPorIdViejo.get(viejo.getId());
                WfNodo copiaPadre = nuevoPorIdViejo.get(viejo.getNodoPadre().getId());
                copiaActual.setNodoPadre(copiaPadre);
                wfNodoRepository.save(copiaActual);
            }
        }

        List<Long> idsOrigen = nodosOrigen.stream().map(WfNodo::getId).toList();

        List<WfNodoAccion> accionesOrigen = wfNodoAccionRepository.findByNodoIdIn(idsOrigen);
        for (WfNodoAccion viejaAccion : accionesOrigen) {
            WfNodoAccion copia = new WfNodoAccion();
            copia.setNodo(nuevoPorIdViejo.get(viejaAccion.getNodo().getId()));
            copia.setMomentoId(viejaAccion.getMomentoId());
            copia.setMomentoRootId(viejaAccion.getMomentoRootId());
            copia.setHandlerKey(viejaAccion.getHandlerKey());
            copia.setOrden(viejaAccion.getOrden());
            copia.setBloqueante(viejaAccion.getBloqueante());
            copia.setConfigJson(viejaAccion.getConfigJson());
            copia.setActivo(viejaAccion.getActivo());
            wfNodoAccionRepository.save(copia);
        }

        List<WfTransicion> transicionesOrigen = wfTransicionRepository.findByFlujoVersionId(flujoVersionOrigenId);
        for (WfTransicion vieja : transicionesOrigen) {
            WfTransicion copia = new WfTransicion();
            copia.setFlujoVersion(destino);
            copia.setNodoOrigen(nuevoPorIdViejo.get(vieja.getNodoOrigen().getId()));
            copia.setNodoDestino(nuevoPorIdViejo.get(vieja.getNodoDestino().getId()));
            copia.setCondicionExpr(vieja.getCondicionExpr());
            copia.setOrdenEvaluacion(vieja.getOrdenEvaluacion());
            copia.setEsDefault(vieja.getEsDefault());
            wfTransicionRepository.save(copia);
        }

        return new int[] {nodosOrigen.size(), accionesOrigen.size(), transicionesOrigen.size()};
    }
}
