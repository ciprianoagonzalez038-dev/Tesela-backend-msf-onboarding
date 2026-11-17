package com.springboot.cloud.cagr.workflow.web.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.testsupport.FlujoOnboardingPublicadoExtension;

/**
 * {@code GET /api/admin/instancias/anomalas} (ver CLAUDE.md, "Desborde del contador de
 * intentos") — siembra una instancia con {@code intentos} exactamente en el umbral configurado
 * (aparece) y otra un intento por debajo (no aparece). Umbral bajado a 5 vía
 * {@code @TestPropertySource} para no depender del default (10) ni de datos de otras instancias
 * en la misma base compartida — las aserciones buscan el propio {@code instanciaId} dentro de la
 * lista en vez de asumir su tamaño exacto, precisamente por eso.
 *
 * <p>{@link FlujoOnboardingPublicadoExtension} deja v1 PUBLICADA antes de cada test y la
 * restaura después, siempre — ver su Javadoc.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles({"local", "test"})
@TestPropertySource(properties = "PASO_UMBRAL_ALERTA_INTENTOS=5")
@ExtendWith(FlujoOnboardingPublicadoExtension.class)
class AdminAnomaliaControllerTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private WfNodoRepository wfNodoRepository;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @Autowired
    private PrNodoInstanciaRepository prNodoInstanciaRepository;

    private String instanciaIdPorEncima;
    private String instanciaIdPorDebajo;

    @BeforeEach
    void prepararInstanciasPublicada() {
        // v1 ya esta PUBLICADA (FlujoOnboardingPublicadoExtension corrio antes).
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        WfFlujoVersion version = wfFlujoVersionRepository.findByFlujoIdAndVersion(flujo.getId(), 1).orElseThrow();
        WfNodo nodoDatosContacto = wfNodoRepository.findByFlujoVersionIdAndCodigo(version.getId(), "DATOS_CONTACTO").orElseThrow();

        InstanciaVista porEncima = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        instanciaIdPorEncima = porEncima.instanciaId();
        fijarIntentosDatosContacto(instanciaIdPorEncima, nodoDatosContacto.getId(), 5);

        InstanciaVista porDebajo = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        instanciaIdPorDebajo = porDebajo.instanciaId();
        fijarIntentosDatosContacto(instanciaIdPorDebajo, nodoDatosContacto.getId(), 4);
    }

    @AfterEach
    void limpiar() {
        if (instanciaIdPorEncima != null) {
            prInstanciaRepository.findById(instanciaIdPorEncima).ifPresent(prInstanciaRepository::delete);
        }
        if (instanciaIdPorDebajo != null) {
            prInstanciaRepository.findById(instanciaIdPorDebajo).ifPresent(prInstanciaRepository::delete);
        }
    }

    /** Filtra por el id del nodo (no por su codigo): sin sesion de Hibernate abierta fuera de un request/transaccion. */
    private void fijarIntentosDatosContacto(String instanciaId, Long nodoId, int intentos) {
        PrNodoInstancia fila = prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId).stream()
                .filter(f -> f.getNodo().getId().equals(nodoId))
                .findFirst()
                .orElseThrow();
        fila.setIntentos(intentos);
        prNodoInstanciaRepository.saveAndFlush(fila);
    }

    @Test
    void reportaNodosConIntentosEnElUmbralYOmiteLosPorDebajo() throws Exception {
        MvcResult resultado = mockMvc.perform(get("/api/admin/instancias/anomalas"))
                .andExpect(status().isOk())
                .andReturn();

        com.fasterxml.jackson.databind.JsonNode nodos =
                objectMapper.readTree(resultado.getResponse().getContentAsString()).get("nodosConMuchosIntentos");
        List<String> idsReportados = new java.util.ArrayList<>();
        nodos.forEach(n -> idsReportados.add(n.get("instanciaId").asText()));

        assertThat(idsReportados).contains(instanciaIdPorEncima);
        assertThat(idsReportados).doesNotContain(instanciaIdPorDebajo);
    }
}
