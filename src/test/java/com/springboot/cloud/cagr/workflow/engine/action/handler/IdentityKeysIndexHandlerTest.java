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
import com.springboot.cloud.cagr.workflow.domain.PrInstanciaClave;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.action.ActionContext;
import com.springboot.cloud.cagr.workflow.engine.action.ActionResult;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaClaveRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;

/**
 * {@link IdentityKeysIndexHandler} invocado directamente (no vía
 * {@code WorkflowEngine.enviarPaso}) para controlar exactamente el
 * {@code salidaPaso} de cada escenario de normalizacion.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class IdentityKeysIndexHandlerTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Autowired
    private IdentityKeysIndexHandler handler;

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private WfNodoRepository wfNodoRepository;

    @Autowired
    private PrInstanciaClaveRepository prInstanciaClaveRepository;

    @Autowired
    private CatalogService catalogService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String instanciaId;
    private Long nodoInstanciaId;
    private WfNodo nodoDatosContacto;

    @BeforeEach
    void prepararInstanciaEnDatosContacto() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        WfFlujoVersion version = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        wfFlujoVersionRepository.saveAndFlush(version);

        InstanciaVista instanciaVista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        instanciaId = instanciaVista.instanciaId();
        nodoInstanciaId = instanciaVista.pasoActual().nodoInstanciaId();
        nodoDatosContacto = wfNodoRepository.findByFlujoVersionIdAndCodigo(version.getId(), "DATOS_CONTACTO").orElseThrow();
    }

    private ActionContext contextoCon(JsonNode salida) {
        JsonNode vacio = objectMapper.createObjectNode();
        return new ActionContext(instanciaId, nodoInstanciaId, nodoDatosContacto, null, salida, Map.of(), vacio);
    }

    @Test
    void normalizaCorreoAMinusculasYTrimYTelefonoASoloDigitos() throws Exception {
        JsonNode salida = objectMapper.readTree(
                "{\"correo\":\"  Juan.Perez@Example.COM \",\"indicativo\":\"+57\",\"telefono\":\"300-123-4567\"}");

        ActionResult resultado = handler.execute(contextoCon(salida));

        assertThat(resultado.esFallo()).isFalse();

        List<PrInstanciaClave> claves = prInstanciaClaveRepository.findByInstanciaId(instanciaId);
        assertThat(claves).hasSize(2);
        assertThat(claves.stream().filter(c -> c.getClaveTipo().equals("CORREO")).findFirst().orElseThrow().getClaveValor())
                .isEqualTo("juan.perez@example.com");
        assertThat(claves.stream().filter(c -> c.getClaveTipo().equals("TELEFONO")).findFirst().orElseThrow().getClaveValor())
                .isEqualTo("3001234567");
    }

    @Test
    void noDuplicaUnaClaveYaRegistradaParaLaMismaInstancia() throws Exception {
        JsonNode salida = objectMapper.readTree("{\"correo\":\"a@b.com\",\"indicativo\":\"+57\",\"telefono\":\"3001234567\"}");
        handler.execute(contextoCon(salida));

        JsonNode segundaSalida = objectMapper.readTree("{\"correo\":\"otro@b.com\",\"indicativo\":\"+57\",\"telefono\":\"3009999999\"}");
        handler.execute(contextoCon(segundaSalida));

        List<PrInstanciaClave> claves = prInstanciaClaveRepository.findByInstanciaId(instanciaId);
        assertThat(claves).hasSize(2);
        assertThat(claves.stream().filter(c -> c.getClaveTipo().equals("CORREO")).findFirst().orElseThrow().getClaveValor())
                .isEqualTo("a@b.com");
    }
}
