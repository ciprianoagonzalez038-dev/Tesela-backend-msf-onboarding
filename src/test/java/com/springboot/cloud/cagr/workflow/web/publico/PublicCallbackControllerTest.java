package com.springboot.cloud.cagr.workflow.web.publico;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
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
import com.springboot.cloud.cagr.workflow.domain.PrEventoToken;
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.engine.action.handler.EmailValidationSendHandler;
import com.springboot.cloud.cagr.workflow.engine.action.handler.OnboardingValidationProperties;
import com.springboot.cloud.cagr.workflow.repository.PrEventoTokenRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.testsupport.FlujoOnboardingPublicadoExtension;
import com.springboot.cloud.cagr.workflow.testsupport.LogCapture;

/**
 * NO usa {@code @Transactional} — mismo motivo que
 * {@code OnboardingControllerTest} (esta clase tambien pasa por
 * {@code IdempotencyService} indirectamente al crear instancias via
 * {@code OnboardingController}). Limpieza explicita en {@link #limpiar()}.
 *
 * <p>{@link FlujoOnboardingPublicadoExtension} deja v1 PUBLICADA antes de cada test y la
 * restaura después, siempre — ver su Javadoc.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles({"local", "test"})
@ExtendWith(FlujoOnboardingPublicadoExtension.class)
class PublicCallbackControllerTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";
    private static final Pattern PATRON_TOKEN_CORREO = Pattern.compile("token=([A-Za-z0-9_-]+)");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @Autowired
    private PrEventoTokenRepository prEventoTokenRepository;

    @Autowired
    private OnboardingValidationProperties validationProperties;

    private final List<String> instanciasCreadas = new ArrayList<>();

    @AfterEach
    void limpiar() {
        instanciasCreadas.forEach(id -> prInstanciaRepository.findById(id).ifPresent(prInstanciaRepository::delete));
        instanciasCreadas.clear();
    }

    private record InstanciaConTokenCorreo(String instanciaId, String token) {
    }

    /**
     * Crea una instancia y envia DATOS_CONTACTO, lo que avanza a VALIDACION_CORREO y dispara
     * EMAIL_VALIDATION_SEND (AL_ENTRAR de ese nodo) — captura el token real desde ahi, no de un
     * envio posterior de VALIDACION_CORREO (esa accion no vuelve a dispararse al enviarlo, solo al
     * entrar).
     */
    private InstanciaConTokenCorreo crearInstanciaHastaValidacionCorreo() throws Exception {
        MvcResult crear = mockMvc.perform(post("/api/v1/onboarding/instancias")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigoFlujo\":\"" + CODIGO_FLUJO + "\",\"deviceId\":\"d\",\"referenciaExterna\":\"r\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String instanciaId = objectMapper.readTree(crear.getResponse().getContentAsString()).get("instanciaId").asText();
        instanciasCreadas.add(instanciaId);

        String token;
        try (LogCapture captura = LogCapture.attach(EmailValidationSendHandler.class)) {
            mockMvc.perform(post("/api/v1/onboarding/instancias/" + instanciaId + "/pasos/DATOS_CONTACTO")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"salida\":{\"correo\":\"juan.perez@example.com\",\"indicativo\":\"+57\",\"telefono\":\"3001234567\"}}"))
                    .andExpect(status().isOk());
            token = captura.extraerPrimero(PATRON_TOKEN_CORREO);
        }
        return new InstanciaConTokenCorreo(instanciaId, token);
    }

    @Test
    void tokenValidoAvanzaElFlujoYRedirigeAExito() throws Exception {
        InstanciaConTokenCorreo creada = crearInstanciaHastaValidacionCorreo();
        String instanciaId = creada.instanciaId();
        String token = creada.token();

        mockMvc.perform(get("/api/v1/publico/validacion-correo").param("token", token))
                .andExpect(status().isFound())
                .andExpect(header()
                        .string("Location", validationProperties.getUrlExito()));

        mockMvc.perform(get("/api/v1/onboarding/instancias/" + instanciaId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pasoActual.codigoNodo").value("CODIGO_OTP"));
    }

    @Test
    void tokenInexistenteVencidoYConsumidoRedirigenTodosAlMismoMotivoGenerico() throws Exception {
        String urlErrorEsperada = validationProperties.getUrlError() + "?motivo=invalido";

        // 1. Token que nunca existio.
        mockMvc.perform(get("/api/v1/publico/validacion-correo").param("token", "token-que-nunca-existio"))
                .andExpect(status().isFound())
                .andExpect(header()
                        .string("Location", urlErrorEsperada));

        // 2. Token vencido, plantado directamente (mismo mecanismo que OtpHandlersTest). Reusa la
        // fila real de pr_nodo_instancia del token real ya creado, para no tocar un proxy fuera de
        // sesion pidiendole su codigo (getNodo().getId() si es seguro; getNodo().getCodigo() no).
        InstanciaConTokenCorreo creada = crearInstanciaHastaValidacionCorreo();
        String instanciaId = creada.instanciaId();
        PrEventoToken tokenReal = prEventoTokenRepository.findByTokenHash(sha256Hex(creada.token())).orElseThrow();
        PrNodoInstancia nodoValidacion = tokenReal.getNodoInstancia();
        String tokenVencido = "token-de-prueba-vencido-" + UUID.randomUUID();
        PrEventoToken eventoVencido = new PrEventoToken();
        eventoVencido.setId(UUID.randomUUID().toString());
        eventoVencido.setInstancia(prInstanciaRepository.getReferenceById(instanciaId));
        eventoVencido.setNodoInstancia(nodoValidacion);
        eventoVencido.setTokenHash(sha256Hex(tokenVencido));
        eventoVencido.setProposito("VALIDACION_CORREO");
        eventoVencido.setExpiraEn(LocalDateTime.now().minusMinutes(1));
        prEventoTokenRepository.saveAndFlush(eventoVencido);

        mockMvc.perform(get("/api/v1/publico/validacion-correo").param("token", tokenVencido))
                .andExpect(status().isFound())
                .andExpect(header()
                        .string("Location", urlErrorEsperada));

        // 3. Token ya consumido.
        String tokenConsumido = "token-de-prueba-consumido-" + UUID.randomUUID();
        PrEventoToken eventoConsumido = new PrEventoToken();
        eventoConsumido.setId(UUID.randomUUID().toString());
        eventoConsumido.setInstancia(prInstanciaRepository.getReferenceById(instanciaId));
        eventoConsumido.setNodoInstancia(nodoValidacion);
        eventoConsumido.setTokenHash(sha256Hex(tokenConsumido));
        eventoConsumido.setProposito("VALIDACION_CORREO");
        eventoConsumido.setExpiraEn(LocalDateTime.now().plusMinutes(30));
        eventoConsumido.setConsumidoEn(LocalDateTime.now().minusMinutes(1));
        prEventoTokenRepository.saveAndFlush(eventoConsumido);

        mockMvc.perform(get("/api/v1/publico/validacion-correo").param("token", tokenConsumido))
                .andExpect(status().isFound())
                .andExpect(header()
                        .string("Location", urlErrorEsperada));
    }

    private String sha256Hex(String texto) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(texto.getBytes(StandardCharsets.UTF_8));
        return java.util.HexFormat.of().formatHex(hash);
    }
}
