package com.springboot.cloud.cagr.workflow.web.admin;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.engine.WorkflowStepProperties;
import com.springboot.cloud.cagr.workflow.repository.PrIdempotenciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrIdempotenciaRepository.ConteoIdempotenciaPorInstancia;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.web.admin.dto.AnomaliaIdempotenciaDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.AnomaliaNodoDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.AnomaliasResponseDto;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * <p><b>RUTA ADMINISTRATIVA.</b> Observabilidad de instancias con conteos anomalos — nodos con
 * muchos intentos y instancias con muchas filas de idempotencia en la ultima hora (ver CLAUDE.md,
 * "Desborde del contador de intentos"). Estado consultado en vivo (no en memoria, a diferencia de
 * {@link AdminJobController}) — sin autenticacion todavia, mismas consideraciones de seguridad que
 * el resto de {@code web/admin/}.</p>
 */
@RestController
@RequestMapping("/api/admin/instancias")
@Tag(name = "Administración de instancias", description = "Observabilidad de instancias con conteos anomalos (rutas administrativas).")
public class AdminAnomaliaController {

    private final PrNodoInstanciaRepository prNodoInstanciaRepository;
    private final PrIdempotenciaRepository prIdempotenciaRepository;
    private final WorkflowStepProperties workflowStepProperties;
    private final AnomaliaProperties anomaliaProperties;

    public AdminAnomaliaController(
            PrNodoInstanciaRepository prNodoInstanciaRepository,
            PrIdempotenciaRepository prIdempotenciaRepository,
            WorkflowStepProperties workflowStepProperties,
            AnomaliaProperties anomaliaProperties) {
        this.prNodoInstanciaRepository = prNodoInstanciaRepository;
        this.prIdempotenciaRepository = prIdempotenciaRepository;
        this.workflowStepProperties = workflowStepProperties;
        this.anomaliaProperties = anomaliaProperties;
    }

    @GetMapping("/anomalas")
    @Operation(summary = "Nodos con muchos intentos e instancias con mucha idempotencia en la ultima hora")
    public ResponseEntity<AnomaliasResponseDto> anomalas() {
        List<AnomaliaNodoDto> nodos = prNodoInstanciaRepository
                .findByIntentosGreaterThanEqualOrderByIntentosDesc(workflowStepProperties.getUmbralAlertaIntentos())
                .stream()
                .map(this::aNodoDto)
                .toList();

        LocalDateTime desde = LocalDateTime.now().minusHours(1);
        List<AnomaliaIdempotenciaDto> idempotencia = prIdempotenciaRepository
                .contarPorInstanciaDesde(desde, anomaliaProperties.getUmbralIdempotenciaUltimaHora())
                .stream()
                .map(this::aIdempotenciaDto)
                .toList();

        return ResponseEntity.ok(new AnomaliasResponseDto(nodos, idempotencia));
    }

    private AnomaliaNodoDto aNodoDto(PrNodoInstancia nodoInstancia) {
        return new AnomaliaNodoDto(
                nodoInstancia.getInstancia().getId(), nodoInstancia.getNodo().getCodigo(), nodoInstancia.getIntentos());
    }

    private AnomaliaIdempotenciaDto aIdempotenciaDto(ConteoIdempotenciaPorInstancia conteo) {
        return new AnomaliaIdempotenciaDto(conteo.getInstanciaId(), conteo.getTotal());
    }
}
