package com.springboot.cloud.cagr.workflow.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.testsupport.FlujoOnboardingPublicadoExtension;

/**
 * Rate limit por instanciaId (Defecto 3, ver CLAUDE.md "Reenvio de pasos asincronos") — clase
 * SEPARADA de {@code OnboardingControllerTest} a proposito: el limite bajo forzado aqui via
 * {@code @TestPropertySource} rompería las demas pruebas si compartieran contexto/config. NO usa
 * {@code @Transactional}: {@code IdempotencyService} sigue con {@code REQUIRES_NEW} para el
 * registro "en curso" — mismo motivo documentado en {@code OnboardingControllerTest}. Limpieza
 * explicita en {@code @AfterEach}.
 *
 * <p>Deja {@code PASO_MAX_INTENTOS} en su default (50, nunca alcanzado en las 4
 * peticiones de esta prueba) — {@code OnboardingMaxIntentosTest} es la contraparte simetrica: prueba
 * el tope de intentos con el rate limit deliberadamente alto. Cada mecanismo se verifica aislado
 * del otro (ver CLAUDE.md, "Desborde del contador de intentos").</p>
 *
 * <p>{@link FlujoOnboardingPublicadoExtension} deja v1 PUBLICADA antes de cada test y la
 * restaura después, siempre — ver su Javadoc.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles({"local", "test"})
@TestPropertySource(properties = "RATE_LIMIT_MAX_PETICIONES_POR_MINUTO=3")
@ExtendWith(FlujoOnboardingPublicadoExtension.class)
class OnboardingRateLimitTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    private String instanciaId;

    @BeforeEach
    void prepararInstanciaPublicada() throws Exception {
        // v1 ya esta PUBLICADA (FlujoOnboardingPublicadoExtension corrio antes).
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
    void superarElLimitePorMinutoDevuelve429ConRetryAfter() throws Exception {
        // El @BeforeEach ya conto como 1 peticion sobre esta instancia? No: crearInstancia no lleva
        // instanciaId (no se limita, ver diseño). Las 3 primeras GET quedan dentro del limite (3).
        for (int i = 1; i <= 3; i++) {
            mockMvc.perform(get("/api/v1/onboarding/instancias/" + instanciaId))
                    .andExpect(status().isOk());
        }

        // La 4ta supera el limite -> 429
        mockMvc.perform(get("/api/v1/onboarding/instancias/" + instanciaId))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.codigo").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(header().exists("Retry-After"));
    }
}
