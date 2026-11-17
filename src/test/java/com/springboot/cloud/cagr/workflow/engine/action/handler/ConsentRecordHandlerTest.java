package com.springboot.cloud.cagr.workflow.engine.action.handler;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.PrConsentimiento;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.action.ActionContext;
import com.springboot.cloud.cagr.workflow.engine.action.ActionResult;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.repository.PrConsentimientoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;

/**
 * {@link ConsentRecordHandler} invocado directamente sobre el nodo
 * {@code CONSENTIMIENTO_BIOMETRICO} (obligatorio=true en el seed).
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class ConsentRecordHandlerTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Autowired
    private ConsentRecordHandler handler;

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private WfNodoRepository wfNodoRepository;

    @Autowired
    private PrConsentimientoRepository prConsentimientoRepository;

    @Autowired
    private CatalogService catalogService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String instanciaId;
    private Long nodoInstanciaId;
    private WfNodo nodoConsentimiento;

    @BeforeEach
    void prepararInstancia() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        WfFlujoVersion version = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        wfFlujoVersionRepository.saveAndFlush(version);

        InstanciaVista instanciaVista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        instanciaId = instanciaVista.instanciaId();
        // No importa que el paso actual real sea DATOS_CONTACTO: el handler no depende del
        // estado de la instancia, solo de la fila de pr_nodo_instancia que se le pase.
        nodoInstanciaId = instanciaVista.pasoActual().nodoInstanciaId();
        nodoConsentimiento = wfNodoRepository.findByFlujoVersionIdAndCodigo(version.getId(), "CONSENTIMIENTO_BIOMETRICO")
                .orElseThrow();
    }

    private ActionContext contextoCon(JsonNode salida) {
        JsonNode vacio = objectMapper.createObjectNode();
        return new ActionContext(instanciaId, nodoInstanciaId, nodoConsentimiento, null, salida, Map.of(), vacio);
    }

    @Test
    void obligatorioYNoOtorgadoFallaSinPersistirNada() throws Exception {
        ActionResult resultado = handler.execute(contextoCon(objectMapper.readTree("{\"otorgado\":false}")));

        assertThat(resultado.esFallo()).isTrue();
        assertThat(resultado.errorCodigo()).isEqualTo("CONSENTIMIENTO_OBLIGATORIO_NO_OTORGADO");

        List<PrConsentimiento> filas = prConsentimientoRepository.findByInstanciaIdOrderByRegistradoEnAsc(instanciaId);
        assertThat(filas).isEmpty();
    }

    @Test
    void otorgadoPersisteFilaConLosDatosCorrectos() throws Exception {
        ActionResult resultado = handler.execute(contextoCon(objectMapper.readTree("{\"otorgado\":true}")));

        assertThat(resultado.esFallo()).isFalse();

        List<PrConsentimiento> filas = prConsentimientoRepository.findByInstanciaIdOrderByRegistradoEnAsc(instanciaId);
        assertThat(filas).hasSize(1);
        PrConsentimiento fila = filas.get(0);
        assertThat(fila.getFinalidadCodigo()).isEqualTo("BIOMETRIA");
        assertThat(fila.getOtorgado()).isTrue();
        assertThat(fila.getTextoVersion()).isEqualTo("2026-08-v1");
        assertThat(fila.getTextoHash()).hasSize(64);
        assertThat(fila.getIp()).isEqualTo("127.0.0.1");
    }
}
