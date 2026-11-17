package com.springboot.cloud.cagr.workflow.web.admin;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfTipoAccion;
import com.springboot.cloud.cagr.workflow.domain.WfTipoAccionCampo;
import com.springboot.cloud.cagr.workflow.domain.WfTipoPaso;
import com.springboot.cloud.cagr.workflow.domain.WfTipoPasoCampo;
import com.springboot.cloud.cagr.workflow.exception.TipoMetadatoNotFoundException;
import com.springboot.cloud.cagr.workflow.repository.WfTipoAccionCampoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfTipoAccionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfTipoPasoCampoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfTipoPasoRepository;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CampoConfigDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.TipoAccionDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.TipoPasoDto;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * <p><b>RUTAS ADMINISTRATIVAS, SOLO LECTURA — a propósito.</b> Expone el catálogo de metadatos
 * (nombres humanos, descripciones, campos de configuración) que el wizard de configuración de
 * flujos en {@code app_admin_web} (otro proyecto, otro prompt) va a consumir para armar sus
 * formularios sin exponer {@code render_key}/{@code handler_key}/{@code config_json} crudos.</p>
 *
 * <p><b>Sin CRUD de escritura</b>: agregar un tipo de pantalla o de acción nueva es trabajo de
 * desarrollo (implica escribir el widget Flutter o el {@code StepActionHandler} real, no solo
 * una fila de catálogo) — no un formulario para que un funcional lo haga. Quien implementa una
 * pantalla/handler nuevo agrega su fila via SQL (mismo patrón que
 * {@code sql/13_seed_catalogo_metadatos_wf.sql}), no via este controller.</p>
 */
@RestController
@RequestMapping("/api/admin/metadatos")
@Tag(name = "Administración de metadatos", description = "Catálogo de tipos de pantalla y acciones para el wizard de configuración de flujos (solo lectura).")
public class AdminMetadatosController {

    private final WfTipoPasoRepository wfTipoPasoRepository;
    private final WfTipoPasoCampoRepository wfTipoPasoCampoRepository;
    private final WfTipoAccionRepository wfTipoAccionRepository;
    private final WfTipoAccionCampoRepository wfTipoAccionCampoRepository;
    private final CatalogService catalogService;
    private final ObjectMapper objectMapper;

    public AdminMetadatosController(
            WfTipoPasoRepository wfTipoPasoRepository,
            WfTipoPasoCampoRepository wfTipoPasoCampoRepository,
            WfTipoAccionRepository wfTipoAccionRepository,
            WfTipoAccionCampoRepository wfTipoAccionCampoRepository,
            CatalogService catalogService,
            ObjectMapper objectMapper) {
        this.wfTipoPasoRepository = wfTipoPasoRepository;
        this.wfTipoPasoCampoRepository = wfTipoPasoCampoRepository;
        this.wfTipoAccionRepository = wfTipoAccionRepository;
        this.wfTipoAccionCampoRepository = wfTipoAccionCampoRepository;
        this.catalogService = catalogService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/tipos-paso")
    @Operation(summary = "Lista el catalogo de tipos de pantalla, con sus campos de configuracion anidados")
    public ResponseEntity<List<TipoPasoDto>> listarTiposPaso(
            @RequestParam(required = false, defaultValue = "false") boolean soloDisponibles) {
        List<WfTipoPaso> tipos = wfTipoPasoRepository.findAllByOrderByOrdenAsc();
        List<TipoPasoDto> dtos = tipos.stream()
                .filter(t -> !soloDisponibles || esDisponible(t.getEstadoId()))
                .map(this::aTipoPasoDto)
                .toList();
        return ResponseEntity.ok(dtos);
    }

    @GetMapping("/tipos-paso/{renderKey}")
    @Operation(summary = "Detalle de un tipo de pantalla por su render_key")
    public ResponseEntity<TipoPasoDto> obtenerTipoPaso(@PathVariable String renderKey) {
        WfTipoPaso tipo = wfTipoPasoRepository.findByRenderKey(renderKey)
                .orElseThrow(() -> new TipoMetadatoNotFoundException(
                        "No existe un wf_tipo_paso con render_key '" + renderKey + "'"));
        return ResponseEntity.ok(aTipoPasoDto(tipo));
    }

    @GetMapping("/tipos-accion")
    @Operation(summary = "Lista el catalogo de acciones automaticas, con sus campos de configuracion anidados")
    public ResponseEntity<List<TipoAccionDto>> listarTiposAccion(
            @RequestParam(required = false, defaultValue = "false") boolean soloDisponibles) {
        List<WfTipoAccion> tipos = wfTipoAccionRepository.findAllByOrderByOrdenAsc();
        List<TipoAccionDto> dtos = tipos.stream()
                .filter(t -> !soloDisponibles || esDisponible(t.getEstadoId()))
                .map(this::aTipoAccionDto)
                .toList();
        return ResponseEntity.ok(dtos);
    }

    @GetMapping("/tipos-accion/{handlerKey}")
    @Operation(summary = "Detalle de una accion automatica por su handler_key")
    public ResponseEntity<TipoAccionDto> obtenerTipoAccion(@PathVariable String handlerKey) {
        WfTipoAccion tipo = wfTipoAccionRepository.findByHandlerKey(handlerKey)
                .orElseThrow(() -> new TipoMetadatoNotFoundException(
                        "No existe un wf_tipo_accion con handler_key '" + handlerKey + "'"));
        return ResponseEntity.ok(aTipoAccionDto(tipo));
    }

    // ── Mapeo manual (sin MapStruct, consistente con el resto del ecosistema) ─

    private boolean esDisponible(Long estadoId) {
        return CatalogCodes.DISPONIBLE.equals(catalogService.codigoPorId(estadoId));
    }

    private TipoPasoDto aTipoPasoDto(WfTipoPaso tipo) {
        List<CampoConfigDto> campos = wfTipoPasoCampoRepository.findByTipoPasoIdOrderByOrdenAsc(tipo.getId())
                .stream().map(this::aCampoConfigDto).toList();
        return new TipoPasoDto(
                tipo.getRenderKey(),
                tipo.getNombreHumano(),
                tipo.getDescripcion(),
                tipo.getIcono(),
                catalogService.codigoPorId(tipo.getEstadoId()),
                tipo.getAsincrono(),
                tipo.getOrden(),
                campos,
                parseJsonOrNull(tipo.getSchemaSalidaJson()),
                tipo.getSchemaConfigurable());
    }

    private TipoAccionDto aTipoAccionDto(WfTipoAccion tipo) {
        List<CampoConfigDto> campos = wfTipoAccionCampoRepository.findByTipoAccionIdOrderByOrdenAsc(tipo.getId())
                .stream().map(this::aCampoConfigDto).toList();
        return new TipoAccionDto(
                tipo.getHandlerKey(),
                tipo.getNombreHumano(),
                tipo.getDescripcion(),
                catalogService.codigoPorId(tipo.getEstadoId()),
                leerMomentosPermitidos(tipo.getMomentosPermitidos()),
                tipo.getOrden(),
                campos);
    }

    private CampoConfigDto aCampoConfigDto(WfTipoPasoCampo c) {
        return new CampoConfigDto(
                c.getRutaConfig(), c.getEtiqueta(), c.getAyuda(),
                catalogService.codigoPorId(c.getTipoDatoId()), c.getObligatorio(), c.getValorPorDefecto(),
                c.getOrden(), parseJsonOrNull(c.getOpcionesJson()), parseJsonOrNull(c.getValidacionJson()));
    }

    private CampoConfigDto aCampoConfigDto(WfTipoAccionCampo c) {
        return new CampoConfigDto(
                c.getRutaConfig(), c.getEtiqueta(), c.getAyuda(),
                catalogService.codigoPorId(c.getTipoDatoId()), c.getObligatorio(), c.getValorPorDefecto(),
                c.getOrden(), parseJsonOrNull(c.getOpcionesJson()), parseJsonOrNull(c.getValidacionJson()));
    }

    private List<String> leerMomentosPermitidos(String json) {
        JsonNode nodo = parseJsonOrNull(json);
        if (nodo == null || !nodo.isArray()) {
            return List.of();
        }
        return objectMapper.convertValue(nodo, new TypeReference<List<String>>() { });
    }

    private JsonNode parseJsonOrNull(String json) {
        if (json == null) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON invalido almacenado en base de datos: " + json, e);
        }
    }
}
