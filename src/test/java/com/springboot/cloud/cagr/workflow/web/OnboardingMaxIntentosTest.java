package com.springboot.cloud.cagr.workflow.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.testsupport.FlujoOnboardingPublicadoExtension;

/**
 * Tope duro de intentos vía HTTP (ver CLAUDE.md, "Desborde del contador de intentos") — clase
 * SEPARADA de {@code OnboardingRateLimitTest} a propósito, con el rate limit deliberadamente alto
 * ({@code RATE_LIMIT_MAX_PETICIONES_POR_MINUTO=1000}) para probar el tope de intentos
 * de forma AISLADA: si esta prueba pasara solo porque el rate limit tambien se disparo, no
 * probaria nada sobre el tope en si. Simétricamente, {@code OnboardingRateLimitTest} deja
 * {@code PASO_MAX_INTENTOS} en su default (50, nunca alcanzado en sus 4 peticiones)
 * — ambos mecanismos se verifican de forma independiente.
 *
 * <p>{@link FlujoOnboardingPublicadoExtension} deja v1 PUBLICADA antes de cada test y la
 * restaura después, siempre — ver su Javadoc.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles({"local", "test"})
@TestPropertySource(properties = {
        "PASO_MAX_INTENTOS=2",
        "RATE_LIMIT_MAX_PETICIONES_POR_MINUTO=1000"
})
@ExtendWith(FlujoOnboardingPublicadoExtension.class)
class OnboardingMaxIntentosTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";
    private static final String PAYLOAD_DATOS_CONTACTO =
            "{\"salida\":{\"correo\":\"cap@test.com\",\"indicativo\":\"+57\",\"telefono\":\"3000000000\"}}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @Autowired
    private PrNodoInstanciaRepository prNodoInstanciaRepository;

    @Autowired
    private WfNodoRepository wfNodoRepository;

    private String instanciaId;
    private Long versionId;

    @BeforeEach
    void prepararInstanciaPublicada() throws Exception {
        // v1 ya esta PUBLICADA (FlujoOnboardingPublicadoExtension corrio antes).
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        versionId = wfFlujoVersionRepository.findByFlujoIdAndVersion(flujo.getId(), 1).orElseThrow().getId();

        MvcResult crear = mockMvc.perform(post("/api/v1/onboarding/instancias")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigoFlujo\":\"" + CODIGO_FLUJO + "\",\"deviceId\":\"d\",\"referenciaExterna\":\"r\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        instanciaId = objectMapper.readTree(crear.getResponse().getContentAsString()).get("instanciaId").asText();
    }

    @AfterEach
    void limpiar() {
        if (instanciaId != null) {
            prInstanciaRepository.findById(instanciaId).ifPresent(prInstanciaRepository::delete);
        }
    }

    @Test
    void superarElTopeDeIntentosDevuelve429ConCodigoDistinguible() throws Exception {
        // Fija "intentos" directamente al tope configurado (2) — mismo mecanismo que dejo el
        // incidente real en la base de datos, sin tener que reenviar el paso cientos de veces.
        // Filtra por el id del nodo (no por su codigo): fuera de una transaccion/request no hay
        // sesion de Hibernate abierta para inicializar el proxy LAZY de PrNodoInstancia.nodo, y
        // getId() sobre un proxy no lo inicializa.
        WfNodo nodoDatosContacto = wfNodoRepository.findByFlujoVersionIdAndCodigo(versionId, "DATOS_CONTACTO").orElseThrow();
        PrNodoInstancia fila = prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId).stream()
                .filter(f -> f.getNodo().getId().equals(nodoDatosContacto.getId()))
                .findFirst()
                .orElseThrow();
        fila.setIntentos(2);
        prNodoInstanciaRepository.saveAndFlush(fila);

        mockMvc.perform(post("/api/v1/onboarding/instancias/" + instanciaId + "/pasos/DATOS_CONTACTO")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PAYLOAD_DATOS_CONTACTO))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.codigo").value("LIMITE_INTENTOS_EXCEDIDO"));

        PrNodoInstancia recargada = prNodoInstanciaRepository.findById(fila.getId()).orElseThrow();
        assertThat(recargada.getIntentos()).isEqualTo(2);
    }
}
