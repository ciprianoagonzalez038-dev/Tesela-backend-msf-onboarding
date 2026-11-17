package com.springboot.cloud.cagr.workflow.web.admin;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.springboot.cloud.cagr.workflow.scheduler.JobStatusRegistry;
import com.springboot.cloud.cagr.workflow.scheduler.JobStatusSnapshot;
import com.springboot.cloud.cagr.workflow.web.admin.dto.JobEstadoDto;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * <p><b>RUTA ADMINISTRATIVA.</b> Observabilidad de los 4 jobs de mantenimiento
 * ({@code workflow.scheduler}) — ultima ejecucion, filas evaluadas/procesadas/fallidas, si esta
 * habilitado. Estado en memoria ({@link JobStatusRegistry}), no persistido. Mismas
 * consideraciones de seguridad que el resto de {@code web/admin/}: sin autenticacion todavia.</p>
 */
@RestController
@RequestMapping("/api/admin/jobs")
@Tag(name = "Administración de jobs", description = "Observabilidad de los jobs programados de mantenimiento (rutas administrativas).")
public class AdminJobController {

    private final JobStatusRegistry jobStatusRegistry;

    public AdminJobController(JobStatusRegistry jobStatusRegistry) {
        this.jobStatusRegistry = jobStatusRegistry;
    }

    @GetMapping("/estado")
    @Operation(summary = "Ultima ejecucion, filas procesadas y estado habilitado/deshabilitado de cada job")
    public ResponseEntity<List<JobEstadoDto>> estado() {
        List<JobEstadoDto> resultado = jobStatusRegistry.todos().stream()
                .map(this::aDto)
                .toList();
        return ResponseEntity.ok(resultado);
    }

    private JobEstadoDto aDto(JobStatusSnapshot s) {
        return new JobEstadoDto(
                s.jobId(), s.ultimaEjecucion(), s.habilitado(), s.filasEvaluadas(), s.filasProcesadas(), s.filasFallidas(), s.duracionMs());
    }
}
