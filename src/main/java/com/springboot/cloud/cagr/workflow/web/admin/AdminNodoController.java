package com.springboot.cloud.cagr.workflow.web.admin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.engine.AccionAdminService;
import com.springboot.cloud.cagr.workflow.engine.NodoAdminService;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.web.admin.dto.AccionDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.AccionOperacionResultadoDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ActualizarAccionRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ActualizarNodoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CambiarActivoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CrearAccionRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CrearNodoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.MoverNodoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.NodoArbolDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.NodoOperacionResultadoDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ReordenarNodoRequest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * <p><b>RUTAS ADMINISTRATIVAS.</b> CRUD del arbol de nodos de una {@code wf_flujo_version} —
 * la pieza que permite al wizard de {@code app_admin_web} armar/editar flujos de verdad. Toda
 * la orquestacion (clonado automatico si la version no esta en BORRADOR, invalidacion de
 * cache, re-validacion) vive en {@link NodoAdminService}; este controller solo traduce
 * HTTP ↔ servicio. Mismas advertencias de seguridad que {@link AdminFlowController} (sin
 * autenticacion todavia, D11).</p>
 *
 * <p>{@code GET .../arbol} es la UNICA ruta de lectura de este controller y deliberadamente
 * NO reutiliza {@code FlowDefinitionService} (esa cache es solo-activos y sirve ejecucion real;
 * esta vista de administracion necesita ver TODO, incluidos nodos inactivos, siempre fresca —
 * ver CLAUDE.md, "CRUD de nodos — GET arbol").</p>
 */
@RestController
@RequestMapping("/api/admin/flujos/versiones/{id}/nodos")
@Tag(name = "Administración de nodos", description = "CRUD del arbol de nodos de una version de flujo (rutas administrativas).")
public class AdminNodoController {

    private final NodoAdminService nodoAdminService;
    private final AccionAdminService accionAdminService;
    private final WfNodoRepository wfNodoRepository;
    private final CatalogService catalogService;

    public AdminNodoController(
            NodoAdminService nodoAdminService,
            AccionAdminService accionAdminService,
            WfNodoRepository wfNodoRepository,
            CatalogService catalogService) {
        this.nodoAdminService = nodoAdminService;
        this.accionAdminService = accionAdminService;
        this.wfNodoRepository = wfNodoRepository;
        this.catalogService = catalogService;
    }

    @PostMapping
    @Operation(summary = "Crea un nodo nuevo bajo codigoPadre (siempre estructural, ver CLAUDE.md)")
    public ResponseEntity<NodoOperacionResultadoDto> crear(@PathVariable Long id, @Valid @RequestBody CrearNodoRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(nodoAdminService.crear(id, request));
    }

    @PutMapping("/{codigo}")
    @Operation(summary = "Edita un nodo existente (cosmetico o estructural segun que campos cambien)")
    public ResponseEntity<NodoOperacionResultadoDto> actualizar(
            @PathVariable Long id, @PathVariable String codigo, @Valid @RequestBody ActualizarNodoRequest request) {
        return ResponseEntity.ok(nodoAdminService.actualizar(id, codigo, request));
    }

    @PostMapping("/{codigo}/mover")
    @Operation(summary = "Mueve un nodo a un padre nuevo (siempre estructural)")
    public ResponseEntity<NodoOperacionResultadoDto> mover(
            @PathVariable Long id, @PathVariable String codigo, @Valid @RequestBody MoverNodoRequest request) {
        return ResponseEntity.ok(nodoAdminService.mover(id, codigo, request));
    }

    @PostMapping("/{codigo}/desactivar")
    @Operation(summary = "Desactiva (soft-delete) un nodo — nunca se borra fisicamente (siempre estructural)")
    public ResponseEntity<NodoOperacionResultadoDto> desactivar(
            @PathVariable Long id, @PathVariable String codigo, @Valid @RequestBody CambiarActivoRequest request) {
        return ResponseEntity.ok(nodoAdminService.desactivar(id, codigo, request));
    }

    @PostMapping("/{codigo}/reactivar")
    @Operation(summary = "Reactiva un nodo previamente desactivado, al final de los hermanos activos de su padre")
    public ResponseEntity<NodoOperacionResultadoDto> reactivar(
            @PathVariable Long id, @PathVariable String codigo, @Valid @RequestBody CambiarActivoRequest request) {
        return ResponseEntity.ok(nodoAdminService.reactivar(id, codigo, request));
    }

    @PostMapping("/{codigo}/reordenar")
    @Operation(summary = "Reordena los hijos ACTIVOS del nodo (padre) direccionado en la URL")
    public ResponseEntity<NodoOperacionResultadoDto> reordenar(
            @PathVariable Long id, @PathVariable String codigo, @Valid @RequestBody ReordenarNodoRequest request) {
        return ResponseEntity.ok(nodoAdminService.reordenar(id, codigo, request));
    }

    @GetMapping("/{codigo}/acciones")
    @Operation(summary = "Lista las acciones de un nodo, activas e inactivas -- vista administrativa, nunca cacheada")
    public ResponseEntity<List<AccionDto>> listarAcciones(@PathVariable Long id, @PathVariable String codigo) {
        return ResponseEntity.ok(accionAdminService.listar(id, codigo));
    }

    @PostMapping("/{codigo}/acciones")
    @Operation(summary = "Asocia una accion automatica a un nodo PASO (siempre estructural, ver CLAUDE.md)")
    public ResponseEntity<AccionOperacionResultadoDto> crearAccion(
            @PathVariable Long id, @PathVariable String codigo, @Valid @RequestBody CrearAccionRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(accionAdminService.crear(id, codigo, request));
    }

    @PutMapping("/{codigo}/acciones/{accionId}")
    @Operation(summary = "Edita configJson/bloqueante de una accion existente (cosmetico o estructural segun que cambie)")
    public ResponseEntity<AccionOperacionResultadoDto> actualizarAccion(
            @PathVariable Long id, @PathVariable String codigo, @PathVariable Long accionId,
            @Valid @RequestBody ActualizarAccionRequest request) {
        return ResponseEntity.ok(accionAdminService.actualizar(id, codigo, accionId, request));
    }

    @PostMapping("/{codigo}/acciones/{accionId}/activar")
    @Operation(summary = "Reactiva una accion previamente desactivada (siempre estructural)")
    public ResponseEntity<AccionOperacionResultadoDto> activarAccion(
            @PathVariable Long id, @PathVariable String codigo, @PathVariable Long accionId,
            @Valid @RequestBody CambiarActivoRequest request) {
        return ResponseEntity.ok(accionAdminService.activar(id, codigo, accionId, request));
    }

    @PostMapping("/{codigo}/acciones/{accionId}/desactivar")
    @Operation(summary = "Desactiva una accion -- nunca se borra fisicamente (siempre estructural)")
    public ResponseEntity<AccionOperacionResultadoDto> desactivarAccion(
            @PathVariable Long id, @PathVariable String codigo, @PathVariable Long accionId,
            @Valid @RequestBody CambiarActivoRequest request) {
        return ResponseEntity.ok(accionAdminService.desactivar(id, codigo, accionId, request));
    }

    @GetMapping("/arbol")
    @Operation(summary = "Arbol completo de la version, incluidos nodos inactivos -- nunca cacheado")
    public ResponseEntity<List<NodoArbolDto>> arbol(@PathVariable Long id) {
        List<WfNodo> todos = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(id);
        Map<Long, List<WfNodo>> hijosPorPadreId = new LinkedHashMap<>();
        List<WfNodo> raices = new ArrayList<>();
        for (WfNodo n : todos) {
            if (n.getNodoPadre() == null) {
                raices.add(n);
            } else {
                hijosPorPadreId.computeIfAbsent(n.getNodoPadre().getId(), k -> new ArrayList<>()).add(n);
            }
        }
        hijosPorPadreId.values().forEach(lista -> lista.sort((a, b) -> Integer.compare(a.getOrden(), b.getOrden())));
        raices.sort((a, b) -> Integer.compare(a.getOrden(), b.getOrden()));

        return ResponseEntity.ok(raices.stream().map(r -> aArbolDto(r, hijosPorPadreId)).toList());
    }

    private NodoArbolDto aArbolDto(WfNodo nodo, Map<Long, List<WfNodo>> hijosPorPadreId) {
        List<NodoArbolDto> hijos = hijosPorPadreId.getOrDefault(nodo.getId(), List.of()).stream()
                .map(h -> aArbolDto(h, hijosPorPadreId))
                .collect(Collectors.toList());
        return new NodoArbolDto(
                nodo.getCodigo(), catalogService.codigoPorId(nodo.getTipoNodoId()), nodo.getNombre(),
                nodo.getOrden(), nodo.getNivel(), nodo.getActivo(), hijos);
    }
}
