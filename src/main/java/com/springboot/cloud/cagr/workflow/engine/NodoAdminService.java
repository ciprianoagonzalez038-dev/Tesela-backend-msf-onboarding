package com.springboot.cloud.cagr.workflow.engine;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.domain.WfTipoPaso;
import com.springboot.cloud.cagr.workflow.engine.validation.FlowValidationService;
import com.springboot.cloud.cagr.workflow.engine.validation.ValidationIssue;
import com.springboot.cloud.cagr.workflow.engine.validation.ValidationReport;
import com.springboot.cloud.cagr.workflow.exception.CatalogCodeNotFoundException;
import com.springboot.cloud.cagr.workflow.exception.NodoOperacionInvalidaException;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfTipoPasoRepository;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ActualizarNodoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CambiarActivoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CrearNodoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.MoverNodoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.NodoDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.NodoOperacionResultadoDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ReordenarNodoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ValidationIssueDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ValidationReportDto;

/**
 * Orquesta el CRUD de nodos: clasifica el cambio (cosmetico/estructural, via {@link
 * NodoCambioClasificador}), decide si clona la version o aplica directo (via {@link
 * ClonadoEstructuralService}, compartido con {@code AccionAdminService}), delega el recalculo
 * real a {@link WfNodoArbolService}, invalida la cache de {@link FlowDefinitionService} y
 * re-valida con {@link FlowValidationService} tras cada escritura. Ver CLAUDE.md, "CRUD de
 * nodos — clonado automatico".
 */
@Service
public class NodoAdminService {

    private final WfFlujoVersionRepository wfFlujoVersionRepository;
    private final WfNodoRepository wfNodoRepository;
    private final WfTipoPasoRepository wfTipoPasoRepository;
    private final CatalogService catalogService;
    private final WfNodoArbolService wfNodoArbolService;
    private final NodoCambioClasificador nodoCambioClasificador;
    private final ConfigJsonCampoValidator configJsonCampoValidator;
    private final ClonadoEstructuralService clonadoEstructuralService;
    private final FlowValidationService flowValidationService;
    private final FlowDefinitionService flowDefinitionService;

    public NodoAdminService(
            WfFlujoVersionRepository wfFlujoVersionRepository,
            WfNodoRepository wfNodoRepository,
            WfTipoPasoRepository wfTipoPasoRepository,
            CatalogService catalogService,
            WfNodoArbolService wfNodoArbolService,
            NodoCambioClasificador nodoCambioClasificador,
            ConfigJsonCampoValidator configJsonCampoValidator,
            ClonadoEstructuralService clonadoEstructuralService,
            FlowValidationService flowValidationService,
            FlowDefinitionService flowDefinitionService) {
        this.wfFlujoVersionRepository = wfFlujoVersionRepository;
        this.wfNodoRepository = wfNodoRepository;
        this.wfTipoPasoRepository = wfTipoPasoRepository;
        this.catalogService = catalogService;
        this.wfNodoArbolService = wfNodoArbolService;
        this.nodoCambioClasificador = nodoCambioClasificador;
        this.configJsonCampoValidator = configJsonCampoValidator;
        this.clonadoEstructuralService = clonadoEstructuralService;
        this.flowValidationService = flowValidationService;
        this.flowDefinitionService = flowDefinitionService;
    }

    @Transactional
    public NodoOperacionResultadoDto crear(Long flujoVersionId, CrearNodoRequest request) {
        DestinoEstructural destino = clonadoEstructuralService.resolver(flujoVersionId, request.usuario(), request.notasCambio());

        WfNodo nuevo = new WfNodo();
        nuevo.setCodigo(request.codigo());
        nuevo.setTipoNodoId(catalogService.idPorCodigo(CatalogCodes.TIPOS_NODO, request.tipoNodo()));
        nuevo.setTipoNodoRootId(catalogService.idRaiz(CatalogCodes.TIPOS_NODO));
        nuevo.setNombre(request.nombre());
        nuevo.setObligatorio(Boolean.TRUE.equals(request.obligatorio()));
        nuevo.setTimeoutSegundos(request.timeoutSegundos());
        nuevo.setConfigJson(textoDe(request.configJson(), "{}"));
        nuevo.setSchemaEntrada(textoDe(request.schemaEntrada(), null));

        if (CatalogCodes.PASO.equals(request.tipoNodo())) {
            WfFlujo flujo = wfFlujoVersionRepository.getReferenceById(destino.versionId()).getFlujo();
            aplicarTipoPaso(nuevo, flujo, request.renderKey(), request.configJson(),
                    request.estadoEntradaId(), request.estadoResultanteId());
        } else {
            nuevo.setEstadoEntradaId(request.estadoEntradaId());
            nuevo.setEstadoResultanteId(request.estadoResultanteId());
            nuevo.setAsincrono(Boolean.TRUE.equals(request.asincrono()));
            if (CatalogCodes.SUBFLUJO.equals(request.tipoNodo())) {
                if (request.subflujoVersionId() == null) {
                    throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.TIPO_NODO_INVALIDO,
                            "subflujoVersionId es obligatorio para un nodo SUBFLUJO");
                }
                nuevo.setSubflujoVersion(wfFlujoVersionRepository.getReferenceById(request.subflujoVersionId()));
            }
        }

        WfNodo guardado = wfNodoArbolService.insertar(destino.versionId(), request.codigoPadre(), nuevo);
        return finalizar(destino, guardado);
    }

    @Transactional
    public NodoOperacionResultadoDto actualizar(Long flujoVersionId, String codigo, ActualizarNodoRequest request) {
        WfNodo actual = buscarNodo(flujoVersionId, codigo);
        boolean cosmetico = nodoCambioClasificador.esCambioCosmetico(actual, request);

        DestinoEstructural destino = cosmetico
                ? new DestinoEstructural(flujoVersionId, false, 0)
                : clonadoEstructuralService.resolver(flujoVersionId, request.usuario(), request.notasCambio());
        WfNodo objetivo = destino.borradorCreado() ? buscarNodo(destino.versionId(), codigo) : actual;

        String tipo = catalogService.codigoPorId(objetivo.getTipoNodoId());
        if (CatalogCodes.PASO.equals(tipo)) {
            WfFlujo flujo = objetivo.getFlujoVersion().getFlujo();
            aplicarTipoPaso(objetivo, flujo, request.renderKey() != null ? request.renderKey() : objetivo.getRenderKey(),
                    request.configJson(), request.estadoEntradaId(), request.estadoResultanteId());
        } else if (request.renderKey() != null) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.TIPO_NODO_INVALIDO,
                    "El nodo '" + codigo + "' no es de tipo PASO: no admite renderKey. El tipo no es editable "
                            + "(ver CLAUDE.md) -- desactive este nodo y cree uno nuevo si necesita cambiarlo");
        } else {
            objetivo.setAsincrono(request.asincrono());
            objetivo.setEstadoEntradaId(request.estadoEntradaId());
            objetivo.setEstadoResultanteId(request.estadoResultanteId());
        }

        objetivo.setNombre(request.nombre());
        objetivo.setObligatorio(request.obligatorio());
        objetivo.setTimeoutSegundos(request.timeoutSegundos());
        objetivo.setConfigJson(textoDe(request.configJson(), "{}"));
        objetivo.setSchemaEntrada(textoDe(request.schemaEntrada(), null));
        wfNodoRepository.save(objetivo);

        return finalizar(destino, objetivo);
    }

    @Transactional
    public NodoOperacionResultadoDto mover(Long flujoVersionId, String codigo, MoverNodoRequest request) {
        DestinoEstructural destino = clonadoEstructuralService.resolver(flujoVersionId, request.usuario(), request.notasCambio());
        WfNodo nodo = wfNodoArbolService.mover(destino.versionId(), codigo, request.nuevoCodigoPadre());
        return finalizar(destino, nodo);
    }

    @Transactional
    public NodoOperacionResultadoDto desactivar(Long flujoVersionId, String codigo, CambiarActivoRequest request) {
        DestinoEstructural destino = clonadoEstructuralService.resolver(flujoVersionId, request.usuario(), request.notasCambio());
        WfNodo nodo = wfNodoArbolService.desactivar(destino.versionId(), codigo);
        return finalizar(destino, nodo);
    }

    @Transactional
    public NodoOperacionResultadoDto reactivar(Long flujoVersionId, String codigo, CambiarActivoRequest request) {
        DestinoEstructural destino = clonadoEstructuralService.resolver(flujoVersionId, request.usuario(), request.notasCambio());
        WfNodo nodo = wfNodoArbolService.reactivar(destino.versionId(), codigo);
        return finalizar(destino, nodo);
    }

    @Transactional
    public NodoOperacionResultadoDto reordenar(Long flujoVersionId, String codigoPadre, ReordenarNodoRequest request) {
        DestinoEstructural destino = clonadoEstructuralService.resolver(flujoVersionId, request.usuario(), request.notasCambio());
        wfNodoArbolService.reordenar(destino.versionId(), codigoPadre, request.codigosEnOrden());
        return finalizar(destino, buscarNodo(destino.versionId(), codigoPadre));
    }

    // ── Orquestacion comun ────────────────────────────────────────────────

    /**
     * {@code estadoEntradaIdSolicitado}/{@code estadoResultanteIdSolicitado} son lo que el
     * request pidio (siempre {@code null} desde que estos campos se movieron al catalogo de
     * tipos, ver CLAUDE.md) -- se reciben para poder RECHAZAR de forma explicita si un llamador
     * todavia los manda, en vez de ignorarlos en silencio.
     */
    private void aplicarTipoPaso(WfNodo nodo, WfFlujo flujo, String renderKey, JsonNode configJson,
            Long estadoEntradaIdSolicitado, Long estadoResultanteIdSolicitado) {
        if (estadoEntradaIdSolicitado != null || estadoResultanteIdSolicitado != null) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.ESTADO_NO_CONFIGURABLE_POR_NODO,
                    "estadoEntradaId/estadoResultanteId ya no se configuran al crear o editar un nodo PASO -- "
                            + "los define el tipo de pantalla en el catalogo (wf_tipo_paso). Quite esos campos "
                            + "del request.");
        }
        if (renderKey == null || renderKey.isBlank()) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.TIPO_NODO_INVALIDO,
                    "renderKey es obligatorio para un nodo PASO");
        }
        WfTipoPaso tipoPaso = wfTipoPasoRepository.findByRenderKey(renderKey)
                .orElseThrow(() -> new NodoOperacionInvalidaException(
                        NodoOperacionInvalidaException.RENDER_KEY_NO_DISPONIBLE,
                        "No existe un wf_tipo_paso con render_key '" + renderKey + "'"));
        if (!CatalogCodes.DISPONIBLE.equals(catalogService.codigoPorId(tipoPaso.getEstadoId()))) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.RENDER_KEY_NO_DISPONIBLE,
                    "El tipo de pantalla '" + renderKey + "' no esta DISPONIBLE");
        }
        configJsonCampoValidator.validar(tipoPaso.getId(), configJson);

        nodo.setRenderKey(renderKey);
        nodo.setAsincrono(tipoPaso.getAsincrono());
        // schema_salida SIEMPRE se copia desde el catalogo -- nunca lo decide el request (ver CLAUDE.md).
        nodo.setSchemaSalida(tipoPaso.getSchemaSalidaJson());
        // Mismo criterio: los estados los define el TIPO, resueltos contra el catalogo del FLUJO
        // consumidor -- un id fijo en wf_tipo_paso ataria el tipo al catalogo del primer proceso
        // que lo use (ver CLAUDE.md, "estados movidos al catalogo de tipos").
        nodo.setEstadoEntradaId(
                resolverEstadoDelTipo(tipoPaso, flujo, tipoPaso.getEstadoEntradaCodigo(), "estado de entrada"));
        nodo.setEstadoResultanteId(
                resolverEstadoDelTipo(tipoPaso, flujo, tipoPaso.getEstadoResultanteCodigo(), "estado resultante"));
    }

    /**
     * Resuelve el codigo de estado que declara el TIPO contra el catalogo de estados del FLUJO
     * consumidor -- primera linea de defensa (la segunda es R27 en {@link FlowValidationService},
     * la red por si el catalogo cambia despues o alguien inserta por SQL). Si el codigo no
     * resuelve, el mensaje es accionable para un funcional: que codigo falta, en que catalogo, y
     * que tipo de pantalla lo pide -- nunca la excepcion tecnica cruda.
     */
    private Long resolverEstadoDelTipo(WfTipoPaso tipoPaso, WfFlujo flujo, String codigoEstado, String etiquetaCampo) {
        if (codigoEstado == null) {
            return null;
        }
        String raizCodigo = catalogService.codigoPorId(flujo.getCatalogoEstadosRootId());
        try {
            return catalogService.idPorCodigo(raizCodigo, codigoEstado);
        } catch (CatalogCodeNotFoundException e) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.ESTADO_TIPO_PASO_NO_RESUELTO,
                    "El tipo de pantalla '" + tipoPaso.getNombreHumano() + "' (render_key '"
                            + tipoPaso.getRenderKey() + "') necesita el " + etiquetaCampo + " '" + codigoEstado
                            + "' en el catalogo de este proceso ('" + raizCodigo + "'), pero ese codigo no existe "
                            + "ahi. Agregue el estado '" + codigoEstado + "' al catalogo del proceso, o contacte "
                            + "a soporte tecnico.");
        }
    }

    private WfNodo buscarNodo(Long flujoVersionId, String codigo) {
        return wfNodoRepository.findByFlujoVersionIdAndCodigo(flujoVersionId, codigo)
                .orElseThrow(() -> new NodoOperacionInvalidaException(NodoOperacionInvalidaException.PADRE_REQUERIDO,
                        "No existe un nodo con codigo '" + codigo + "' en la version " + flujoVersionId));
    }

    private NodoOperacionResultadoDto finalizar(DestinoEstructural destino, WfNodo nodo) {
        flowDefinitionService.invalidarCache(destino.versionId());
        ValidationReport reporte = flowValidationService.validarParaPublicacion(destino.versionId());
        String mensaje = destino.borradorCreado()
                ? "La version original tenia " + destino.instanciasEnCursoVersionOrigen()
                        + " instancia(s) en curso: se creo la version " + destino.versionId()
                        + " en BORRADOR con el cambio, la version original no fue modificada."
                : "Cambio aplicado directamente sobre la version " + destino.versionId() + ".";
        return new NodoOperacionResultadoDto(
                destino.versionId(), destino.borradorCreado(), mensaje,
                destino.instanciasEnCursoVersionOrigen(), aNodoDto(nodo), aReportDto(reporte));
    }

    // ── Mapeo manual (sin MapStruct, consistente con el resto del ecosistema) ─

    private String textoDe(JsonNode node, String porDefecto) {
        return node == null || node.isNull() ? porDefecto : node.toString();
    }

    private NodoDto aNodoDto(WfNodo n) {
        return new NodoDto(
                n.getCodigo(),
                n.getNodoPadre() == null ? null : n.getNodoPadre().getCodigo(),
                catalogService.codigoPorId(n.getTipoNodoId()),
                n.getNombre(),
                n.getOrden(),
                n.getRuta(),
                n.getNivel(),
                n.getObligatorio(),
                n.getAsincrono(),
                n.getRenderKey(),
                n.getEstadoEntradaId(),
                n.getEstadoResultanteId(),
                n.getSubflujoVersion() == null ? null : n.getSubflujoVersion().getId(),
                n.getTimeoutSegundos(),
                ConfigJsonUtils.parsearONulo(n.getConfigJson()),
                ConfigJsonUtils.parsearONulo(n.getSchemaEntrada()),
                ConfigJsonUtils.parsearONulo(n.getSchemaSalida()),
                n.getActivo());
    }

    private ValidationReportDto aReportDto(ValidationReport reporte) {
        return new ValidationReportDto(
                !reporte.tieneErrores(),
                reporte.errores().stream().map(this::aIssueDto).toList(),
                reporte.warnings().stream().map(this::aIssueDto).toList());
    }

    private ValidationIssueDto aIssueDto(ValidationIssue issue) {
        return new ValidationIssueDto(issue.severity().name(), issue.regla(), issue.mensaje(), issue.contexto());
    }
}
