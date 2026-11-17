package com.springboot.cloud.cagr.workflow.web.admin;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.springboot.cloud.cagr.commons.exceptions.BusinessException;
import com.springboot.cloud.cagr.workflow.catalog.CatalogException;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CatalogRecargaResultadoDto;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * <p><b>RUTA ADMINISTRATIVA.</b> Recarga manual del catálogo cargado desde ms-lista (ver
 * {@code workflow/catalog/}) — mismo patrón que {@code AdminConfigController}. Sin
 * autenticación todavía, mismas consideraciones de seguridad que el resto de
 * {@code web/admin/}.</p>
 */
@RestController
@RequestMapping("/api/admin/catalogo")
@Tag(name = "Administración de catálogo",
        description = "Recarga manual del catálogo de listados cargado desde ms-lista (rutas administrativas).")
public class AdminCatalogController {

    private final CatalogService catalogService;

    public AdminCatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @PostMapping("/recargar")
    @Operation(summary = "Fuerza una recarga inmediata del catalogo desde ms-lista; "
            + "502 si ms-lista no responde (se conserva el catalogo anterior)")
    public ResponseEntity<CatalogRecargaResultadoDto> recargar() {
        try {
            catalogService.recargar();
        } catch (CatalogException ex) {
            throw new BusinessException(ex.getMessage(), HttpStatus.BAD_GATEWAY);
        }

        return ResponseEntity.ok(new CatalogRecargaResultadoDto(catalogService.totalItems()));
    }
}
