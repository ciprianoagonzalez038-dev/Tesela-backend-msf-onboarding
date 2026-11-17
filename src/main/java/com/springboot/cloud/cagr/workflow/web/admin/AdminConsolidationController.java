package com.springboot.cloud.cagr.workflow.web.admin;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.consolidation.ConsolidationService;
import com.springboot.cloud.cagr.workflow.domain.PrConsolidacion;
import com.springboot.cloud.cagr.workflow.exception.ConsolidationNotFoundException;
import com.springboot.cloud.cagr.workflow.repository.PrConsolidacionRepository;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ConsolidacionResumenDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ErrorResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * <p><b>RUTAS ADMINISTRATIVAS.</b> Consulta y reintento manual del proceso
 * ETL de consolidacion (ver {@code ConsolidationService}). Mismas
 * consideraciones de seguridad que {@code AdminFlowController}: sin
 * autenticacion/autorizacion todavia (ver CLAUDE.md, D11 del CLAUDE.md
 * raiz).</p>
 */
@RestController
@RequestMapping("/api/admin/consolidaciones")
@Tag(name = "Administración de consolidaciones",
        description = "Consulta y reintento manual del proceso ETL de consolidación (rutas administrativas).")
public class AdminConsolidationController {

    private final PrConsolidacionRepository prConsolidacionRepository;
    private final ConsolidationService consolidationService;
    private final CatalogService catalogService;

    public AdminConsolidationController(
            PrConsolidacionRepository prConsolidacionRepository,
            ConsolidationService consolidationService,
            CatalogService catalogService) {
        this.prConsolidacionRepository = prConsolidacionRepository;
        this.consolidationService = consolidationService;
        this.catalogService = catalogService;
    }

    @GetMapping
    @Operation(summary = "Lista las consolidaciones en un estado dado (ej. estado=FALLIDA)")
    public ResponseEntity<List<ConsolidacionResumenDto>> listarPorEstado(@RequestParam String estado) {
        Long estadoId = catalogService.idPorCodigo(CatalogCodes.ESTADOS_CONSOLIDACION, estado);
        List<ConsolidacionResumenDto> resultado = prConsolidacionRepository.findByEstadoIdOrderByIdDesc(estadoId)
                .stream()
                .map(this::aResumenDto)
                .toList();
        return ResponseEntity.ok(resultado);
    }

    @PostMapping("/{instanciaId}/reintentar")
    @Operation(summary = "Reejecuta la consolidación de una instancia; rechaza con 409 si ya está COMPLETADA")
    public ResponseEntity<Object> reintentar(@PathVariable String instanciaId) {
        PrConsolidacion fila = prConsolidacionRepository.findByInstanciaId(instanciaId)
                .orElseThrow(() -> new ConsolidationNotFoundException(instanciaId));

        String estadoActual = catalogService.codigoPorId(fila.getEstadoId());
        if (CatalogCodes.COMPLETADA.equals(estadoActual)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse(
                    "ESTADO_INVALIDO",
                    "La consolidacion de esta instancia ya esta COMPLETADA; no se puede reintentar.",
                    List.of()));
        }

        consolidationService.consolidar(instanciaId);

        PrConsolidacion actualizada = prConsolidacionRepository.findByInstanciaId(instanciaId).orElseThrow();
        return ResponseEntity.ok(aResumenDto(actualizada));
    }

    private ConsolidacionResumenDto aResumenDto(PrConsolidacion fila) {
        return new ConsolidacionResumenDto(
                fila.getInstancia().getId(),
                catalogService.codigoPorId(fila.getEstadoId()),
                fila.getIntentos(),
                fila.getErrorDetalle(),
                fila.getEjecutadoEn());
    }
}
