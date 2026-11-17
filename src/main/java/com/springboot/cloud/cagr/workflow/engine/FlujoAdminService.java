package com.springboot.cloud.cagr.workflow.engine;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.exception.FlowNotFoundException;
import com.springboot.cloud.cagr.workflow.exception.FlujoCodigoDuplicadoException;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CrearFlujoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.DuplicarFlujoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.FlujoVersionCreadaDto;

/**
 * Orquesta la creacion de procesos: {@code crear} (flujo nuevo desde cero) y {@code duplicar}
 * (flujo nuevo copiando el arbol de otro). Ver CLAUDE.md, "API administrativa de flujos —
 * Prioridad 3".
 */
@Service
public class FlujoAdminService {

    private final WfFlujoRepository wfFlujoRepository;
    private final WfFlujoVersionRepository wfFlujoVersionRepository;
    private final WfNodoRepository wfNodoRepository;
    private final CatalogService catalogService;
    private final FlowPublicationService flowPublicationService;

    public FlujoAdminService(
            WfFlujoRepository wfFlujoRepository,
            WfFlujoVersionRepository wfFlujoVersionRepository,
            WfNodoRepository wfNodoRepository,
            CatalogService catalogService,
            FlowPublicationService flowPublicationService) {
        this.wfFlujoRepository = wfFlujoRepository;
        this.wfFlujoVersionRepository = wfFlujoVersionRepository;
        this.wfNodoRepository = wfNodoRepository;
        this.catalogService = catalogService;
        this.flowPublicationService = flowPublicationService;
    }

    /**
     * Crea {@code wf_flujo} + version 1 BORRADOR + nodo raiz (codigo {@code ROOT}, tipo GRUPO).
     * El nodo raiz se inserta directo aqui, no via {@code WfNodoArbolService.insertar}: ese
     * servicio exige siempre un {@code codigoPadre} (nunca crea raices, por diseno del CRUD de
     * nodos) — sin este paso el wizard quedaria con un flujo sin ningun punto donde colgar la
     * primera etapa, sin ninguna via en la API para salir de ese estado.
     */
    @Transactional
    public FlujoVersionCreadaDto crear(CrearFlujoRequest request) {
        rechazarSiCodigoDuplicado(request.codigo());

        WfFlujo flujo = new WfFlujo();
        flujo.setCodigo(request.codigo());
        flujo.setNombre(request.nombre());
        flujo.setDescripcion(request.descripcion());
        flujo.setCatalogoEstadosRootId(catalogService.idRaiz(request.catalogoEstadosCodigo()));
        flujo.setActivo(true);
        wfFlujoRepository.save(flujo);

        WfFlujoVersion version = flowPublicationService.crearVersionInicial(flujo, request.usuario(), request.notasCambio());

        WfNodo raiz = new WfNodo();
        raiz.setFlujoVersion(version);
        raiz.setNodoPadre(null);
        raiz.setCodigo("ROOT");
        raiz.setTipoNodoId(catalogService.idPorCodigo(CatalogCodes.TIPOS_NODO, CatalogCodes.GRUPO));
        raiz.setTipoNodoRootId(catalogService.idRaiz(CatalogCodes.TIPOS_NODO));
        raiz.setNombre(request.nombre());
        raiz.setOrden(1);
        raiz.setRuta("/");
        raiz.setNivel((short) 0);
        raiz.setObligatorio(true);
        raiz.setAsincrono(false);
        raiz.setConfigJson("{}");
        raiz.setActivo(true);
        wfNodoRepository.save(raiz);

        return aFlujoVersionCreadaDto(flujo, version, "ROOT");
    }

    /**
     * Crea un flujo NUEVO (codigo propio) con una version 1 BORRADOR copiando el arbol completo
     * de la version PUBLICADA del origen (si existe) o de la ultima version (si no) — distinto
     * de {@code FlowPublicationService.clonarVersion}, que crea una version nueva del MISMO
     * flujo. Reusa el {@code catalogoEstadosRootId} del origen; no se pide de nuevo.
     */
    @Transactional
    public FlujoVersionCreadaDto duplicar(String codigoOrigen, DuplicarFlujoRequest request) {
        WfFlujo flujoOrigen = wfFlujoRepository.findByCodigo(codigoOrigen)
                .orElseThrow(() -> new FlowNotFoundException("No existe un flujo con codigo '" + codigoOrigen + "'"));
        rechazarSiCodigoDuplicado(request.codigoNuevo());

        Long publicadaId = catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA);
        Long versionOrigenId = wfFlujoVersionRepository.findByFlujoIdAndEstadoId(flujoOrigen.getId(), publicadaId)
                .or(() -> wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujoOrigen.getId()))
                .map(WfFlujoVersion::getId)
                .orElseThrow(() -> new FlowNotFoundException(
                        "El flujo '" + codigoOrigen + "' no tiene ninguna version para duplicar"));

        WfFlujo flujoNuevo = new WfFlujo();
        flujoNuevo.setCodigo(request.codigoNuevo());
        flujoNuevo.setNombre(request.nombreNuevo());
        flujoNuevo.setDescripcion(request.descripcionNuevo());
        flujoNuevo.setCatalogoEstadosRootId(flujoOrigen.getCatalogoEstadosRootId());
        flujoNuevo.setActivo(true);
        wfFlujoRepository.save(flujoNuevo);

        WfFlujoVersion version = flowPublicationService.crearVersionInicialCopiando(
                flujoNuevo, versionOrigenId, request.usuario(), request.notasCambio());

        String nodoRaizCodigo = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(version.getId()).stream()
                .filter(n -> n.getNodoPadre() == null)
                .findFirst()
                .map(WfNodo::getCodigo)
                .orElse(null);

        return aFlujoVersionCreadaDto(flujoNuevo, version, nodoRaizCodigo);
    }

    private void rechazarSiCodigoDuplicado(String codigo) {
        if (wfFlujoRepository.findByCodigo(codigo).isPresent()) {
            throw new FlujoCodigoDuplicadoException("Ya existe un flujo con codigo '" + codigo + "'");
        }
    }

    private FlujoVersionCreadaDto aFlujoVersionCreadaDto(WfFlujo flujo, WfFlujoVersion version, String nodoRaizCodigo) {
        return new FlujoVersionCreadaDto(
                flujo.getCodigo(), version.getId(), version.getVersion(),
                catalogService.codigoPorId(version.getEstadoId()), nodoRaizCodigo);
    }
}
