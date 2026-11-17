package com.springboot.cloud.cagr.workflow.web.admin;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.engine.FlowPublicationService;
import com.springboot.cloud.cagr.workflow.engine.FlujoAdminService;
import com.springboot.cloud.cagr.workflow.engine.model.PublicacionResultado;
import com.springboot.cloud.cagr.workflow.engine.validation.ValidationIssue;
import com.springboot.cloud.cagr.workflow.engine.validation.ValidationReport;
import com.springboot.cloud.cagr.workflow.exception.FlowNotFoundException;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CambiarActivoFlujoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ClonarRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CrearFlujoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.DuplicarFlujoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ErrorResponse;
import com.springboot.cloud.cagr.workflow.web.admin.dto.FlujoConVersionesDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.FlujoDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.FlujoVersionCreadaDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.InstanciasEnCursoDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.PublicacionResultadoDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.PublicarRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ValidationIssueDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ValidationReportDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.VersionResumenDto;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * <p><b>RUTAS ADMINISTRATIVAS.</b> Gestionan la definicion de flujos
 * (listar versiones, validar, publicar, clonar) — NO son las rutas de
 * ejecucion que un usuario final invoca (crear instancia, enviar paso;
 * esas se implementan en un prompt posterior). Deben protegerse en el
 * gateway con un rol distinto al de las rutas de ejecucion. Este
 * microservicio NO implementa seguridad todavia (ver CLAUDE.md, D11 del
 * CLAUDE.md raiz) — sin autenticacion/autorizacion, cualquiera que
 * alcance esta ruta puede publicar o clonar flujos.</p>
 */
@RestController
@RequestMapping("/api/admin/flujos")
@Tag(name = "Administración de flujos", description = "Gestión de definición y publicación de versiones de flujo (rutas administrativas).")
public class AdminFlowController {

    private final WfFlujoRepository wfFlujoRepository;
    private final WfFlujoVersionRepository wfFlujoVersionRepository;
    private final PrInstanciaRepository prInstanciaRepository;
    private final FlowPublicationService flowPublicationService;
    private final FlujoAdminService flujoAdminService;
    private final CatalogService catalogService;

    public AdminFlowController(
            WfFlujoRepository wfFlujoRepository,
            WfFlujoVersionRepository wfFlujoVersionRepository,
            PrInstanciaRepository prInstanciaRepository,
            FlowPublicationService flowPublicationService,
            FlujoAdminService flujoAdminService,
            CatalogService catalogService) {
        this.wfFlujoRepository = wfFlujoRepository;
        this.wfFlujoVersionRepository = wfFlujoVersionRepository;
        this.prInstanciaRepository = prInstanciaRepository;
        this.flowPublicationService = flowPublicationService;
        this.flujoAdminService = flujoAdminService;
        this.catalogService = catalogService;
    }

    @GetMapping
    @Operation(summary = "Lista todos los procesos con sus versiones anidadas")
    public ResponseEntity<List<FlujoConVersionesDto>> listarFlujos() {
        List<FlujoConVersionesDto> flujos = wfFlujoRepository.findAllByOrderByCodigoAsc().stream()
                .map(this::aFlujoConVersionesDto)
                .toList();
        return ResponseEntity.ok(flujos);
    }

    @PostMapping
    @Operation(summary = "Crea un proceso nuevo: flujo + version 1 BORRADOR + nodo raiz")
    public ResponseEntity<FlujoVersionCreadaDto> crear(@Valid @RequestBody CrearFlujoRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(flujoAdminService.crear(request));
    }

    @PostMapping("/{codigoOrigen}/duplicar")
    @Operation(summary = "Duplica un proceso completo en uno nuevo con codigo propio "
            + "(distinto de clonar una version del mismo flujo)")
    public ResponseEntity<FlujoVersionCreadaDto> duplicar(
            @PathVariable String codigoOrigen, @Valid @RequestBody DuplicarFlujoRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(flujoAdminService.duplicar(codigoOrigen, request));
    }

    @GetMapping("/versiones/{id}/instancias-en-curso")
    @Operation(summary = "Cantidad de instancias sin completar de una version")
    public ResponseEntity<InstanciasEnCursoDto> instanciasEnCurso(@PathVariable Long id) {
        return ResponseEntity.ok(new InstanciasEnCursoDto(prInstanciaRepository.countByFlujoVersionIdAndCompletadoEnIsNull(id)));
    }

    @GetMapping("/{codigo}/versiones")
    @Operation(summary = "Lista las versiones de un flujo con su estado, version, fechas y autores")
    public ResponseEntity<List<VersionResumenDto>> listarVersiones(@PathVariable String codigo) {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(codigo)
                .orElseThrow(() -> new FlowNotFoundException("No existe un flujo con codigo '" + codigo + "'"));
        List<VersionResumenDto> versiones = wfFlujoVersionRepository.findByFlujoIdOrderByVersionDesc(flujo.getId())
                .stream()
                .map(this::aResumenDto)
                .toList();
        return ResponseEntity.ok(versiones);
    }

    @GetMapping("/versiones/{id}/validacion")
    @Operation(summary = "Ejecuta la validación de publicación de una versión y devuelve el reporte, sin publicar")
    public ResponseEntity<ValidationReportDto> validar(@PathVariable Long id) {
        ValidationReport reporte = flowPublicationService.validar(id);
        return ResponseEntity.ok(aReportDto(reporte));
    }

    @PostMapping("/versiones/{id}/publicar")
    @Operation(summary = "Publica una versión en BORRADOR tras validarla; requiere confirmar=true")
    public ResponseEntity<Object> publicar(@PathVariable Long id, @Valid @RequestBody PublicarRequest request) {
        if (!request.confirmar()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ErrorResponse(
                    "CONFIRMACION_REQUERIDA",
                    "Debes confirmar explicitamente la publicacion (confirmar=true): una publicacion accidental "
                            + "cambia el flujo para todos los usuarios nuevos.",
                    List.of()));
        }

        PublicacionResultado resultado = flowPublicationService.publicar(id, request.usuario());

        if (resultado.publicada()) {
            return ResponseEntity.ok(new PublicacionResultadoDto(resultado.flujoVersionId(), resultado.estadoResultante()));
        }
        if (resultado.motivoRechazo() == PublicacionResultado.MotivoRechazo.ESTADO_INVALIDO) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse(
                    "ESTADO_INVALIDO",
                    "La version no esta en BORRADOR (estado actual: " + resultado.estadoResultante()
                            + "); las versiones publicadas o retiradas son inmutables.",
                    List.of()));
        }

        List<String> detalles = resultado.reporteValidacion().errores().stream()
                .map(this::formatearIssue)
                .toList();
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(new ErrorResponse(
                "VALIDACION_FALLIDA",
                "La version tiene errores de validacion que impiden publicarla.",
                detalles));
    }

    @PostMapping("/{codigo}/activar")
    @Operation(summary = "Activa un flujo -- permite volver a crear instancias nuevas sobre el (idempotente)")
    public ResponseEntity<FlujoDto> activar(@PathVariable String codigo, @Valid @RequestBody CambiarActivoFlujoRequest request) {
        return ResponseEntity.ok(aFlujoDto(cambiarActivo(codigo, true)));
    }

    @PostMapping("/{codigo}/desactivar")
    @Operation(summary = "Desactiva un flujo -- impide crear instancias nuevas; las instancias en curso siguen "
            + "avanzando hasta completarse (no se ven afectadas, ver CLAUDE.md). Idempotente.")
    public ResponseEntity<FlujoDto> desactivar(@PathVariable String codigo, @Valid @RequestBody CambiarActivoFlujoRequest request) {
        return ResponseEntity.ok(aFlujoDto(cambiarActivo(codigo, false)));
    }

    @PostMapping("/versiones/{id}/clonar")
    @Operation(summary = "Clona una versión (de cualquier estado) en una versión nueva en BORRADOR")
    public ResponseEntity<VersionResumenDto> clonar(@PathVariable Long id, @Valid @RequestBody ClonarRequest request) {
        WfFlujoVersion nueva = flowPublicationService.clonarVersion(id, request.usuario(), request.notasCambio());
        return ResponseEntity.status(HttpStatus.CREATED).body(aResumenDto(nueva));
    }

    private WfFlujo cambiarActivo(String codigo, boolean activo) {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(codigo)
                .orElseThrow(() -> new FlowNotFoundException("No existe un flujo con codigo '" + codigo + "'"));
        flujo.setActivo(activo);
        return wfFlujoRepository.save(flujo);
    }

    // ── Mapeo manual (sin MapStruct, consistente con el resto del ecosistema) ─

    private FlujoDto aFlujoDto(WfFlujo flujo) {
        return new FlujoDto(flujo.getCodigo(), flujo.getNombre(), flujo.getDescripcion(), flujo.getActivo());
    }

    private FlujoConVersionesDto aFlujoConVersionesDto(WfFlujo flujo) {
        List<VersionResumenDto> versiones = wfFlujoVersionRepository.findByFlujoIdOrderByVersionDesc(flujo.getId())
                .stream()
                .map(this::aResumenDto)
                .toList();
        return new FlujoConVersionesDto(flujo.getCodigo(), flujo.getNombre(), flujo.getDescripcion(), flujo.getActivo(), versiones);
    }

    private VersionResumenDto aResumenDto(WfFlujoVersion v) {
        return new VersionResumenDto(
                v.getId(),
                v.getVersion(),
                catalogService.codigoPorId(v.getEstadoId()),
                v.getNotasCambio(),
                v.getCreadoPor(),
                v.getCreadoEn(),
                v.getPublicadoPor(),
                v.getPublicadoEn());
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

    private String formatearIssue(ValidationIssue issue) {
        return issue.regla() + ": " + issue.mensaje() + (issue.contexto() != null ? " (" + issue.contexto() + ")" : "");
    }
}
