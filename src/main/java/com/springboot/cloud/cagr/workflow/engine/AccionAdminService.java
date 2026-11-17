package com.springboot.cloud.cagr.workflow.engine;

import java.util.List;
import java.util.stream.StreamSupport;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.domain.WfNodoAccion;
import com.springboot.cloud.cagr.workflow.domain.WfTipoAccion;
import com.springboot.cloud.cagr.workflow.engine.validation.FlowValidationService;
import com.springboot.cloud.cagr.workflow.engine.validation.ValidationIssue;
import com.springboot.cloud.cagr.workflow.engine.validation.ValidationReport;
import com.springboot.cloud.cagr.workflow.exception.NodoOperacionInvalidaException;
import com.springboot.cloud.cagr.workflow.repository.WfNodoAccionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfTipoAccionRepository;
import com.springboot.cloud.cagr.workflow.web.admin.dto.AccionDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.AccionOperacionResultadoDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ActualizarAccionRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CambiarActivoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CrearAccionRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ValidationIssueDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ValidationReportDto;

/**
 * Orquesta el CRUD de acciones ({@code wf_nodo_accion}): valida {@code handlerKey}/{@code
 * momento}/{@code config_json}, clasifica la edicion (cosmetica/estructural, via {@link
 * NodoCambioClasificador#esCambioAccionCosmetico}) -- crear/activar/desactivar son siempre
 * estructurales por construccion, igual que en el CRUD de nodos --, resuelve el destino via
 * {@link ClonadoEstructuralService} (compartido con {@link NodoAdminService}), invalida la cache
 * de {@link FlowDefinitionService} y re-valida con {@link FlowValidationService} tras cada
 * escritura. Ver CLAUDE.md, "CRUD de acciones".
 *
 * <p>Sin {@code DELETE}: {@code wf_nodo_accion.activo} existe para lo mismo que {@code
 * wf_nodo.activo} -- nunca borrar fisicamente, solo desactivar. Un borrado real ademas rompería
 * la copia que {@code FlowPublicationService.copiarArbol} hace de las acciones al clonar.</p>
 */
@Service
public class AccionAdminService {

    private final WfNodoRepository wfNodoRepository;
    private final WfNodoAccionRepository wfNodoAccionRepository;
    private final WfTipoAccionRepository wfTipoAccionRepository;
    private final CatalogService catalogService;
    private final NodoCambioClasificador nodoCambioClasificador;
    private final ConfigJsonAccionCampoValidator configJsonAccionCampoValidator;
    private final ClonadoEstructuralService clonadoEstructuralService;
    private final FlowValidationService flowValidationService;
    private final FlowDefinitionService flowDefinitionService;

    public AccionAdminService(
            WfNodoRepository wfNodoRepository,
            WfNodoAccionRepository wfNodoAccionRepository,
            WfTipoAccionRepository wfTipoAccionRepository,
            CatalogService catalogService,
            NodoCambioClasificador nodoCambioClasificador,
            ConfigJsonAccionCampoValidator configJsonAccionCampoValidator,
            ClonadoEstructuralService clonadoEstructuralService,
            FlowValidationService flowValidationService,
            FlowDefinitionService flowDefinitionService) {
        this.wfNodoRepository = wfNodoRepository;
        this.wfNodoAccionRepository = wfNodoAccionRepository;
        this.wfTipoAccionRepository = wfTipoAccionRepository;
        this.catalogService = catalogService;
        this.nodoCambioClasificador = nodoCambioClasificador;
        this.configJsonAccionCampoValidator = configJsonAccionCampoValidator;
        this.clonadoEstructuralService = clonadoEstructuralService;
        this.flowValidationService = flowValidationService;
        this.flowDefinitionService = flowDefinitionService;
    }

    @Transactional(readOnly = true)
    public List<AccionDto> listar(Long flujoVersionId, String codigo) {
        WfNodo nodo = buscarNodo(flujoVersionId, codigo);
        return wfNodoAccionRepository.findByNodoIdOrderByOrdenAsc(nodo.getId()).stream().map(this::aAccionDto).toList();
    }

    @Transactional
    public AccionOperacionResultadoDto crear(Long flujoVersionId, String codigo, CrearAccionRequest request) {
        DestinoEstructural destino = clonadoEstructuralService.resolver(flujoVersionId, request.usuario(), request.notasCambio());
        WfNodo nodo = buscarNodo(destino.versionId(), codigo);
        rechazarSiNoEsPaso(nodo);

        WfTipoAccion tipoAccion = validarHandlerKey(request.handlerKey());
        validarMomentoPermitido(tipoAccion, request.momento());
        configJsonAccionCampoValidator.validar(tipoAccion.getId(), request.configJson());
        Long momentoId = catalogService.idPorCodigo(CatalogCodes.MOMENTOS_ACCION, request.momento());

        WfNodoAccion nueva = new WfNodoAccion();
        nueva.setNodo(nodo);
        nueva.setMomentoId(momentoId);
        nueva.setMomentoRootId(catalogService.idRaiz(CatalogCodes.MOMENTOS_ACCION));
        nueva.setHandlerKey(request.handlerKey());
        nueva.setOrden(request.orden() != null ? request.orden() : siguienteOrden(nodo.getId(), momentoId));
        nueva.setBloqueante(request.bloqueante());
        nueva.setConfigJson(textoDe(request.configJson()));
        nueva.setActivo(true);
        wfNodoAccionRepository.save(nueva);

        return finalizar(destino, nueva);
    }

    @Transactional
    public AccionOperacionResultadoDto actualizar(
            Long flujoVersionId, String codigo, Long accionId, ActualizarAccionRequest request) {
        WfNodoAccion actual = buscarAccion(flujoVersionId, codigo, accionId);
        boolean cosmetico = nodoCambioClasificador.esCambioAccionCosmetico(actual, request);

        DestinoEstructural destino = cosmetico
                ? new DestinoEstructural(flujoVersionId, false, 0)
                : clonadoEstructuralService.resolver(flujoVersionId, request.usuario(), request.notasCambio());
        WfNodoAccion objetivo = destino.borradorCreado() ? buscarAccionHomologa(destino.versionId(), actual) : actual;

        WfTipoAccion tipoAccion = wfTipoAccionRepository.findByHandlerKey(objetivo.getHandlerKey())
                .orElseThrow(() -> new NodoOperacionInvalidaException(NodoOperacionInvalidaException.HANDLER_KEY_NO_DISPONIBLE,
                        "El handler_key '" + objetivo.getHandlerKey() + "' de esta accion ya no existe en el catalogo"));
        configJsonAccionCampoValidator.validar(tipoAccion.getId(), request.configJson());

        objetivo.setBloqueante(request.bloqueante());
        objetivo.setConfigJson(textoDe(request.configJson()));
        wfNodoAccionRepository.save(objetivo);

        return finalizar(destino, objetivo);
    }

    @Transactional
    public AccionOperacionResultadoDto activar(Long flujoVersionId, String codigo, Long accionId, CambiarActivoRequest request) {
        return cambiarActivo(flujoVersionId, codigo, accionId, request, true);
    }

    @Transactional
    public AccionOperacionResultadoDto desactivar(Long flujoVersionId, String codigo, Long accionId, CambiarActivoRequest request) {
        return cambiarActivo(flujoVersionId, codigo, accionId, request, false);
    }

    private AccionOperacionResultadoDto cambiarActivo(
            Long flujoVersionId, String codigo, Long accionId, CambiarActivoRequest request, boolean activo) {
        WfNodoAccion actual = buscarAccion(flujoVersionId, codigo, accionId);
        DestinoEstructural destino = clonadoEstructuralService.resolver(flujoVersionId, request.usuario(), request.notasCambio());
        WfNodoAccion objetivo = destino.borradorCreado() ? buscarAccionHomologa(destino.versionId(), actual) : actual;
        objetivo.setActivo(activo);
        wfNodoAccionRepository.save(objetivo);
        return finalizar(destino, objetivo);
    }

    // ── Validaciones ────────────────────────────────────────────────────────

    /**
     * {@code FlowTree.pasos()} -- la unica fuente de "nodo actual" para {@code WorkflowEngine} --
     * filtra por tipo PASO; un GRUPO/SUBFLUJO nunca es el nodo actual de una instancia, asi que
     * cualquier accion configurada ahi nunca se despacharia. Configuracion muerta, silenciosa --
     * rechazo duro en vez de dejarla pasar (ver CLAUDE.md, "CRUD de acciones").
     */
    private void rechazarSiNoEsPaso(WfNodo nodo) {
        String tipo = catalogService.codigoPorId(nodo.getTipoNodoId());
        if (!CatalogCodes.PASO.equals(tipo)) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.NODO_NO_ES_PASO,
                    "El nodo '" + nodo.getCodigo() + "' es de tipo " + tipo + ": las acciones solo se pueden "
                            + "configurar en nodos PASO (un " + tipo + " nunca es el nodo actual de una instancia)");
        }
    }

    private WfTipoAccion validarHandlerKey(String handlerKey) {
        WfTipoAccion tipoAccion = wfTipoAccionRepository.findByHandlerKey(handlerKey)
                .orElseThrow(() -> new NodoOperacionInvalidaException(NodoOperacionInvalidaException.HANDLER_KEY_NO_DISPONIBLE,
                        "No existe un wf_tipo_accion con handler_key '" + handlerKey + "'"));
        if (!CatalogCodes.DISPONIBLE.equals(catalogService.codigoPorId(tipoAccion.getEstadoId()))) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.HANDLER_KEY_NO_DISPONIBLE,
                    "La accion '" + handlerKey + "' no esta DISPONIBLE");
        }
        return tipoAccion;
    }

    /** Hoy informativo en el catalogo (ver Javadoc de {@code WfTipoAccion.momentosPermitidos}) -- pasa a validarse de verdad aca. */
    private void validarMomentoPermitido(WfTipoAccion tipoAccion, String momentoCodigo) {
        JsonNode permitidos = ConfigJsonUtils.parsearONulo(tipoAccion.getMomentosPermitidos());
        boolean permitido = permitidos != null && permitidos.isArray()
                && StreamSupport.stream(permitidos.spliterator(), false).anyMatch(n -> momentoCodigo.equals(n.asText()));
        if (!permitido) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.MOMENTO_NO_PERMITIDO,
                    "El momento '" + momentoCodigo + "' no esta entre los permitidos para la accion '"
                            + tipoAccion.getHandlerKey() + "' (permitidos: " + tipoAccion.getMomentosPermitidos() + ")");
        }
    }

    // ── Busquedas ──────────────────────────────────────────────────────────

    private WfNodo buscarNodo(Long flujoVersionId, String codigo) {
        return wfNodoRepository.findByFlujoVersionIdAndCodigo(flujoVersionId, codigo)
                .orElseThrow(() -> new NodoOperacionInvalidaException(NodoOperacionInvalidaException.PADRE_REQUERIDO,
                        "No existe un nodo con codigo '" + codigo + "' en la version " + flujoVersionId));
    }

    private WfNodoAccion buscarAccion(Long flujoVersionId, String codigo, Long accionId) {
        WfNodo nodo = buscarNodo(flujoVersionId, codigo);
        return wfNodoAccionRepository.findById(accionId)
                .filter(a -> a.getNodo().getId().equals(nodo.getId()))
                .orElseThrow(() -> new NodoOperacionInvalidaException(NodoOperacionInvalidaException.ACCION_NO_ENCONTRADA,
                        "No existe la accion " + accionId + " en el nodo '" + codigo + "' de la version " + flujoVersionId));
    }

    /**
     * Localiza en un clon la accion homologa a {@code original} (que vive en la version origen)
     * por clave logica {@code (codigo del nodo, momentoId, handlerKey, orden)} -- mismo criterio
     * que ya usa el comentario de idempotencia del seed
     * (`sql/05_seed_flujo_onboarding.sql`, "clave logica (nodo_id, momento_id, handler_key)") para
     * identificar una accion sin depender de su id autogenerado, que cambia en cada clon.
     */
    private WfNodoAccion buscarAccionHomologa(Long flujoVersionId, WfNodoAccion original) {
        WfNodo nodo = buscarNodo(flujoVersionId, original.getNodo().getCodigo());
        return wfNodoAccionRepository.findByNodoIdOrderByOrdenAsc(nodo.getId()).stream()
                .filter(a -> a.getMomentoId().equals(original.getMomentoId())
                        && a.getHandlerKey().equals(original.getHandlerKey())
                        && a.getOrden().equals(original.getOrden()))
                .findFirst()
                .orElseThrow(() -> new NodoOperacionInvalidaException(NodoOperacionInvalidaException.ACCION_NO_ENCONTRADA,
                        "No se encontro la accion homologa en la version " + flujoVersionId));
    }

    private Integer siguienteOrden(Long nodoId, Long momentoId) {
        return wfNodoAccionRepository.findByNodoIdOrderByOrdenAsc(nodoId).stream()
                .filter(a -> a.getMomentoId().equals(momentoId))
                .mapToInt(WfNodoAccion::getOrden)
                .max().orElse(0) + 1;
    }

    // ── Mapeo manual (sin MapStruct, consistente con el resto del ecosistema) ─

    private String textoDe(JsonNode node) {
        return node == null || node.isNull() ? null : node.toString();
    }

    private AccionDto aAccionDto(WfNodoAccion a) {
        return new AccionDto(
                a.getId(),
                a.getNodo().getCodigo(),
                catalogService.codigoPorId(a.getMomentoId()),
                a.getHandlerKey(),
                a.getOrden(),
                a.getBloqueante(),
                ConfigJsonUtils.parsearONulo(a.getConfigJson()),
                a.getActivo());
    }

    private AccionOperacionResultadoDto finalizar(DestinoEstructural destino, WfNodoAccion accion) {
        flowDefinitionService.invalidarCache(destino.versionId());
        ValidationReport reporte = flowValidationService.validarParaPublicacion(destino.versionId());
        String mensaje = destino.borradorCreado()
                ? "La version original tenia " + destino.instanciasEnCursoVersionOrigen()
                        + " instancia(s) en curso: se creo la version " + destino.versionId()
                        + " en BORRADOR con el cambio, la version original no fue modificada."
                : "Cambio aplicado directamente sobre la version " + destino.versionId() + ".";
        return new AccionOperacionResultadoDto(
                destino.versionId(), destino.borradorCreado(), mensaje,
                destino.instanciasEnCursoVersionOrigen(), aAccionDto(accion), aReportDto(reporte));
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
