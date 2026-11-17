package com.springboot.cloud.cagr.workflow.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.engine.action.handler.EmailValidationSendHandler;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.testsupport.FlujoOnboardingPublicadoExtension;
import com.springboot.cloud.cagr.workflow.testsupport.LogCapture;

/**
 * Reproduce por HTTP la evidencia real que motivo esta correccion (ver CLAUDE.md, "Pasos
 * asincronos vs pasos con espera"): un nodo asincrono, tras {@code AL_ENTRAR}, queda
 * {@code PENDIENTE} — NO {@code EN_PROCESO} — hasta el primer {@code enviarPaso}. La version
 * anterior de {@code estaEnEsperaDeEventoExterno} solo reconocia {@code EN_PROCESO}, asi que
 * CUALQUIER numero de intentos con la fila en {@code PENDIENTE} (payload invalido o valido) se
 * reprocesaba libremente — exactamente el escenario del incidente de 38516 peticiones, solo que
 * disparable con un solo POST bien formado, sin necesitar loop alguno.
 *
 * <p>Clase SEPARADA de {@code OnboardingControllerTest} (mismo motivo que
 * {@code OnboardingRateLimitTest}/{@code OnboardingMaxIntentosTest}): no {@code @Transactional},
 * limpieza explicita en {@code @AfterEach}. {@link FlujoOnboardingPublicadoExtension} deja v1
 * PUBLICADA antes de cada test y la restaura después, siempre — ver su Javadoc.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles({"local", "test"})
@ExtendWith(FlujoOnboardingPublicadoExtension.class)
class OnboardingAsyncStepGuardTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";
    private static final Pattern PATRON_TOKEN_CORREO = Pattern.compile("token=([A-Za-z0-9_-]+)");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private WfNodoRepository wfNodoRepository;

    @Autowired
    private CatalogService catalogService;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @Autowired
    private PrNodoInstanciaRepository prNodoInstanciaRepository;

    private String instanciaId;
    private Long versionId;

    @BeforeEach
    void prepararInstanciaPublicada() {
        // v1 ya esta PUBLICADA (FlujoOnboardingPublicadoExtension corrio antes).
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        versionId = wfFlujoVersionRepository.findByFlujoIdAndVersion(flujo.getId(), 1).orElseThrow().getId();
    }

    @AfterEach
    void limpiar() {
        if (instanciaId != null) {
            prInstanciaRepository.findById(instanciaId).ifPresent(prInstanciaRepository::delete);
        }
    }

    /** Filtra por el id del nodo (no por su codigo): sin sesion de Hibernate abierta fuera de un request/transaccion. */
    private PrNodoInstancia filaVigenteValidacionCorreo() {
        WfNodo nodoValidacionCorreo = wfNodoRepository.findByFlujoVersionIdAndCodigo(versionId, "VALIDACION_CORREO").orElseThrow();
        return prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId).stream()
                .filter(f -> f.getNodo().getId().equals(nodoValidacionCorreo.getId()))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void unNodoAsincronoNuncaAceptaEnviarPasoYElCallbackSigueAvanzandoElFlujo() throws Exception {
        // 1. Llegar a VALIDACION_CORREO por el flujo normal — captura el token real, disparado por
        // EMAIL_VALIDATION_SEND en AL_ENTRAR (no en un envio posterior de VALIDACION_CORREO).
        MvcResult crear = mockMvc.perform(post("/api/v1/onboarding/instancias")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigoFlujo\":\"" + CODIGO_FLUJO + "\",\"deviceId\":\"d\",\"referenciaExterna\":\"guard-test\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        instanciaId = objectMapper.readTree(crear.getResponse().getContentAsString()).get("instanciaId").asText();

        String token;
        try (LogCapture captura = LogCapture.attach(EmailValidationSendHandler.class)) {
            mockMvc.perform(post("/api/v1/onboarding/instancias/" + instanciaId + "/pasos/DATOS_CONTACTO")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"salida\":{\"correo\":\"guard@test.com\",\"indicativo\":\"+57\",\"telefono\":\"3009998877\"}}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.siguientePaso.codigoNodo").value("VALIDACION_CORREO"));
            token = captura.extraerPrimero(PATRON_TOKEN_CORREO);
        }

        PrNodoInstancia filaInicial = filaVigenteValidacionCorreo();
        assertThat(catalogService.codigoPorId(filaInicial.getEstadoId())).isEqualTo(CatalogCodes.PENDIENTE);
        assertThat(filaInicial.getIntentos()).isEqualTo(0);

        // 2. POST con {"salida":{}} -> 409, no 200. Con el codigo ACTUAL (antes de esta correccion)
        // esto daba 200 SUSPENDIDO: la fila seguia PENDIENTE (nunca llego a EN_PROCESO), asi que el
        // guard basado solo en EN_PROCESO no la reconocia como "ya enviada".
        mockMvc.perform(post("/api/v1/onboarding/instancias/" + instanciaId + "/pasos/VALIDACION_CORREO")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"salida\":{}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("PASO_EN_ESPERA_DE_EVENTO_EXTERNO"));

        // 3. POST con un payload que viola el schema -> TAMBIEN 409, no 422. Prueba que el estado
        // se verifica antes que el schema (con el codigo ACTUAL esto daba 422 VALIDACION_FALLIDA).
        mockMvc.perform(post("/api/v1/onboarding/instancias/" + instanciaId + "/pasos/VALIDACION_CORREO")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"salida\":{\"correo\":\"guard@test.com\",\"indicativo\":\"+57\",\"telefono\":\"3009998877\"}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("PASO_EN_ESPERA_DE_EVENTO_EXTERNO"));

        // 4. intentos NO se incremento en ninguno de los dos rechazos.
        PrNodoInstancia filaTrasRechazos = filaVigenteValidacionCorreo();
        assertThat(filaTrasRechazos.getIntentos()).isEqualTo(0);
        assertThat(catalogService.codigoPorId(filaTrasRechazos.getEstadoId())).isEqualTo(CatalogCodes.PENDIENTE);

        // 5. Invocar el callback del correo -> el flujo SI avanza (completarEventoExterno no
        // depende del estado previo de la fila).
        mockMvc.perform(get("/api/v1/publico/validacion-correo").param("token", token))
                .andExpect(status().isFound());

        mockMvc.perform(get("/api/v1/onboarding/instancias/" + instanciaId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pasoActual.codigoNodo").value("CODIGO_OTP"));
    }
}
