package com.springboot.cloud.cagr.workflow.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.PrInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;

/**
 * Prueba de extremo a extremo del wiring {@code @Scheduled} + {@code SchedulerProperties} +
 * {@code JobStatusRegistry} para el Job 1 (representa el mismo patron de los otros 3 jobs —
 * no se duplica esta prueba para cada uno, ver el reporte de decisiones no cubiertas). La logica
 * de negocio en si (que se expira y que no) ya esta cubierta en detalle por
 * {@code WorkflowEngineExpiracionTest}.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@TestPropertySource(properties = "JOB_EXPIRACION_INSTANCIAS_HABILITADO=true")
@Transactional
class ExpiracionInstanciasJobTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Autowired
    private ExpiracionInstanciasJob job;

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @Autowired
    private CatalogService catalogService;

    @Autowired
    private JobStatusRegistry jobStatusRegistry;

    @BeforeEach
    void publicarVersionSembrada() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        WfFlujoVersion version = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        wfFlujoVersionRepository.saveAndFlush(version);
    }

    @Test
    void elJobHabilitadoExpiraLaInstanciaVencidaYActualizaElEstadoDelJob() {
        InstanciaVista vista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        PrInstancia instancia = prInstanciaRepository.findById(vista.instanciaId()).orElseThrow();
        instancia.setExpiraEn(LocalDateTime.now().minusHours(1));
        prInstanciaRepository.saveAndFlush(instancia);

        job.ejecutar();

        assertThat(catalogService.codigoPorId(
                prInstanciaRepository.findById(vista.instanciaId()).orElseThrow().getEstadoId()))
                .isEqualTo("EXPIRADA");

        JobStatusSnapshot snapshot = jobStatusRegistry.todos().stream()
                .filter(s -> s.jobId().equals(JobStatusRegistry.EXPIRACION_INSTANCIAS))
                .findFirst().orElseThrow();
        assertThat(snapshot.habilitado()).isTrue();
        assertThat(snapshot.ultimaEjecucion()).isNotNull();
        assertThat(snapshot.filasProcesadas()).isGreaterThanOrEqualTo(1);
    }
}
