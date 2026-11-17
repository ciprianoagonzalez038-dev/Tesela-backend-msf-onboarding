package com.springboot.cloud.cagr.workflow.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.PrConsolidacion;
import com.springboot.cloud.cagr.workflow.engine.action.handler.EmailValidationSendHandler;
import com.springboot.cloud.cagr.workflow.engine.action.handler.OtpSendHandler;
import com.springboot.cloud.cagr.workflow.repository.PrConsolidacionRepository;
import com.springboot.cloud.cagr.workflow.repository.PrIdempotenciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.testsupport.FlujoOnboardingPublicadoExtension;
import com.springboot.cloud.cagr.workflow.testsupport.LogCapture;

/**
 * Recorrido de las rutas de EJECUCIÓN por HTTP real (MockMvc, contexto
 * completo — no {@code @WebMvcTest}). NO usa {@code @Transactional}: el
 * INSERT inicial de {@code IdempotencyService} es {@code REQUIRES_NEW} y
 * confirma de verdad en su propia transaccion — envolver el metodo de
 * test en una transaccion de rollback causaria que ese INSERT (en una
 * conexion distinta) intentara referenciar por FK una fila de
 * {@code pr_instancia} todavia sin confirmar en la conexion principal
 * (bloqueo o fallo de FK). Limpieza EXPLICITA en {@link #limpiar()} —
 * mismo patron que {@code IdempotencyServiceTest}.
 *
 * <p>{@link FlujoOnboardingPublicadoExtension} deja v1 PUBLICADA antes de cada test y la
 * restaura después, siempre — ver su Javadoc.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles({"local", "test"})
@ExtendWith(FlujoOnboardingPublicadoExtension.class)
class OnboardingControllerTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";
    private static final Pattern PATRON_TOKEN_CORREO = Pattern.compile("token=([A-Za-z0-9_-]+)");
    private static final Pattern PATRON_CODIGO_OTP = Pattern.compile("codigo='(\\d+)'");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CatalogService catalogService;

    @Autowired
    private PrIdempotenciaRepository prIdempotenciaRepository;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @Autowired
    private PrConsolidacionRepository prConsolidacionRepository;

    private final List<String> instanciasCreadas = new ArrayList<>();

    @AfterEach
    void limpiar() {
        instanciasCreadas.forEach(id -> prInstanciaRepository.findById(id).ifPresent(prInstanciaRepository::delete));
        instanciasCreadas.clear();
        // Filas de pr_idempotencia cuya instancia ya se borro por cascada no quedan (CASCADE),
        // pero las de CREAR_INSTANCIA (instancia_id NULL) no se limpian por esa via. Se acota por
        // el prefijo "idem-test-" que usa el unico test de esta clase que manda Idempotency-Key
        // (ver clave en idempotencyKeyRepetidaDevuelveLaMismaRespuestaYEjecutaUnaSolaVez) — NO se
        // borra con findAll() sin filtrar: eso borraria cualquier otra fila CREAR_INSTANCIA de la
        // base compartida (otra prueba manual, otra sesion) ajena a este test (ver CLAUDE.md,
        // "Aislamiento de tests frente a la base compartida").
        prIdempotenciaRepository.findAll().stream()
                .filter(f -> "CREAR_INSTANCIA".equals(f.getAlcance())
                        && f.getClave() != null && f.getClave().startsWith("idem-test-"))
                .forEach(prIdempotenciaRepository::delete);
    }

    private String crearInstancia(String idempotencyKey) throws Exception {
        String body = "{\"codigoFlujo\":\"" + CODIGO_FLUJO + "\",\"deviceId\":\"device-test\",\"referenciaExterna\":\"ref-test\"}";
        var builder = post("/api/v1/onboarding/instancias").contentType(MediaType.APPLICATION_JSON).content(body);
        if (idempotencyKey != null) {
            builder = builder.header("Idempotency-Key", idempotencyKey);
        }
        MvcResult resultado = mockMvc.perform(builder).andReturn();
        JsonNode json = objectMapper.readTree(resultado.getResponse().getContentAsString());
        String instanciaId = json.get("instanciaId").asText();
        instanciasCreadas.add(instanciaId);
        return instanciaId;
    }

    @Test
    void recorridoCompletoPorHttpDePuntaAPunta() throws Exception {
        MvcResult crear = mockMvc.perform(post("/api/v1/onboarding/instancias")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigoFlujo\":\"" + CODIGO_FLUJO + "\",\"deviceId\":\"d\",\"referenciaExterna\":\"r\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.pasoActual.codigoNodo").value("DATOS_CONTACTO"))
                .andExpect(jsonPath("$.pasoActual.progreso.codigoGrupo").value("CONTACTO"))
                .andReturn();
        String instanciaId = objectMapper.readTree(crear.getResponse().getContentAsString()).get("instanciaId").asText();
        instanciasCreadas.add(instanciaId);

        // DATOS_CONTACTO -> VALIDACION_CORREO. EMAIL_VALIDATION_SEND (AL_ENTRAR de
        // VALIDACION_CORREO) se dispara AQUI, como efecto de avanzar a ese nodo — no al enviar
        // VALIDACION_CORREO — por eso el LogCapture envuelve esta llamada, no la siguiente.
        String tokenCorreo;
        try (LogCapture captura = LogCapture.attach(EmailValidationSendHandler.class)) {
            mockMvc.perform(post("/api/v1/onboarding/instancias/" + instanciaId + "/pasos/DATOS_CONTACTO")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"salida\":{\"correo\":\"juan.perez@example.com\",\"indicativo\":\"+57\",\"telefono\":\"3001234567\"}}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.resultado").value("COMPLETADO"))
                    .andExpect(jsonPath("$.siguientePaso.codigoNodo").value("VALIDACION_CORREO"));
            tokenCorreo = captura.extraerPrimero(PATRON_TOKEN_CORREO);
        }

        // VALIDACION_CORREO (asincrono) NUNCA acepta un enviarPaso, ni siquiera el primero: al
        // llegar aqui (arriba) AL_ENTRAR ya disparo el correo, dejando la fila PENDIENTE — ya
        // esta esperando su evento externo (ver CLAUDE.md, "Pasos asincronos vs pasos con
        // espera"). Reproduce el incidente real documentado ahi: un cliente en loop reenvio este
        // mismo POST 38516 veces sobre una fila que nunca dejaba de estar "recien llegada".
        mockMvc.perform(post("/api/v1/onboarding/instancias/" + instanciaId + "/pasos/VALIDACION_CORREO")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"salida\":{}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("PASO_EN_ESPERA_DE_EVENTO_EXTERNO"));

        // Un segundo intento se comporta igual — no degrada.
        mockMvc.perform(post("/api/v1/onboarding/instancias/" + instanciaId + "/pasos/VALIDACION_CORREO")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"salida\":{}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("PASO_EN_ESPERA_DE_EVENTO_EXTERNO"));

        // Confirma que efectivamente NO avanzo solo: GET sigue mostrando VALIDACION_CORREO.
        mockMvc.perform(get("/api/v1/onboarding/instancias/" + instanciaId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pasoActual.codigoNodo").value("VALIDACION_CORREO"));

        // El navegador hace clic en el link del correo -> avanza a CODIGO_OTP
        String codigoOtp;
        try (LogCapture captura = LogCapture.attach(OtpSendHandler.class)) {
            mockMvc.perform(get("/api/v1/publico/validacion-correo").param("token", tokenCorreo))
                    .andExpect(status().isFound());
            codigoOtp = captura.extraerPrimero(PATRON_CODIGO_OTP);
        }

        mockMvc.perform(get("/api/v1/onboarding/instancias/" + instanciaId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pasoActual.codigoNodo").value("CODIGO_OTP"));

        // CODIGO_OTP -> CONSENTIMIENTO_BIOMETRICO
        mockMvc.perform(post("/api/v1/onboarding/instancias/" + instanciaId + "/pasos/CODIGO_OTP")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"salida\":{\"codigo\":\"" + codigoOtp + "\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultado").value("COMPLETADO"))
                .andExpect(jsonPath("$.siguientePaso.codigoNodo").value("CONSENTIMIENTO_BIOMETRICO"));

        // CONSENTIMIENTO_BIOMETRICO -> BIENVENIDA
        mockMvc.perform(post("/api/v1/onboarding/instancias/" + instanciaId + "/pasos/CONSENTIMIENTO_BIOMETRICO")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"salida\":{\"otorgado\":true}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultado").value("COMPLETADO"))
                .andExpect(jsonPath("$.siguientePaso.codigoNodo").value("BIENVENIDA"));

        // BIENVENIDA -> instancia FINALIZADA
        mockMvc.perform(post("/api/v1/onboarding/instancias/" + instanciaId + "/pasos/BIENVENIDA")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"salida\":{}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultado").value("FINALIZADO"))
                .andExpect(jsonPath("$.siguientePaso").doesNotExist())
                // Ningun campo "id" numerico de wf_nodo/listados debe aparecer en ninguna parte del cuerpo.
                .andExpect(jsonPath("$..id").doesNotExist());

        // PROCESS_CONSOLIDATE (AL_COMPLETAR de BIENVENIDA) ya corrio como efecto del POST anterior —
        // verifica que la consolidacion quedo COMPLETADA con el payload ensamblado correcto. No
        // requiere limpieza aparte: pr_consolidacion cae en el ON DELETE CASCADE desde pr_instancia
        // que borra el @AfterEach de esta clase.
        PrConsolidacion consolidacion = prConsolidacionRepository.findByInstanciaId(instanciaId).orElseThrow();
        assertThat(catalogService.codigoPorId(consolidacion.getEstadoId())).isEqualTo(CatalogCodes.COMPLETADA);
        // Parseado, no comparado como string crudo: MySQL reformatea el JSON al leerlo de vuelta
        // (espacio despues de ":" y ",") — no es un formato que deba fijarse por asercion.
        JsonNode payloadConsolidado = objectMapper.readTree(consolidacion.getPayloadConsolidado());
        assertThat(payloadConsolidado.at("/contacto/correo").asText()).isEqualTo("juan.perez@example.com");
        assertThat(payloadConsolidado.at("/seguridad/otorgado").asBoolean()).isTrue();
    }

    @Test
    void payloadQueViolaSchemaDevuelve422ConErroresPorCampo() throws Exception {
        String instanciaId = crearInstancia(null);

        mockMvc.perform(post("/api/v1/onboarding/instancias/" + instanciaId + "/pasos/DATOS_CONTACTO")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"salida\":{\"correo\":\"correo@valido.com\",\"indicativo\":\"+57\"}}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.resultado").value("VALIDACION_FALLIDA"))
                .andExpect(jsonPath("$.errores[0].codigo").value("REQUIRED"))
                .andExpect(jsonPath("$.siguientePaso").doesNotExist());
    }

    @Test
    void idempotencyKeyRepetidaDevuelveLaMismaRespuestaYEjecutaUnaSolaVez() throws Exception {
        String clave = "idem-test-" + System.nanoTime();
        String body = "{\"codigoFlujo\":\"" + CODIGO_FLUJO + "\",\"deviceId\":\"d\",\"referenciaExterna\":\"r\"}";

        MvcResult primera = mockMvc.perform(post("/api/v1/onboarding/instancias")
                        .header("Idempotency-Key", clave)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn();
        String instanciaId = objectMapper.readTree(primera.getResponse().getContentAsString()).get("instanciaId").asText();
        instanciasCreadas.add(instanciaId);

        MvcResult segunda = mockMvc.perform(post("/api/v1/onboarding/instancias")
                        .header("Idempotency-Key", clave)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn();

        // Misma respuesta (mismo instanciaId): no se creo una segunda instancia. Se compara JSON
        // parseado, no el string crudo — el orden de claves entre la serializacion "en vivo"
        // (Jackson sobre el record) y la almacenada (Jackson sobre el JsonNode leido de
        // pr_idempotencia) no esta garantizado que coincida byte a byte.
        JsonNode jsonPrimera = objectMapper.readTree(primera.getResponse().getContentAsString());
        JsonNode jsonSegunda = objectMapper.readTree(segunda.getResponse().getContentAsString());
        org.assertj.core.api.Assertions.assertThat(jsonSegunda).isEqualTo(jsonPrimera);
        org.assertj.core.api.Assertions.assertThat(jsonSegunda.get("instanciaId").asText()).isEqualTo(instanciaId);
    }

    @Test
    void instanciaInexistenteDevuelve404() throws Exception {
        mockMvc.perform(get("/api/v1/onboarding/instancias/no-existe-esta-instancia"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("INSTANCE_NOT_FOUND"));
    }

    @Test
    void estructuraDevuelveLas3EtapasDelFlujoOnboardingV1EnOrden() throws Exception {
        String instanciaId = crearInstancia(null);

        mockMvc.perform(get("/api/v1/onboarding/instancias/" + instanciaId + "/estructura"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigoFlujo").value(CODIGO_FLUJO))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.etapas.length()").value(3))
                .andExpect(jsonPath("$.etapas[0].codigo").value("CONTACTO"))
                .andExpect(jsonPath("$.etapas[0].nombre").isNotEmpty())
                .andExpect(jsonPath("$.etapas[0].totalPasos").value(3))
                .andExpect(jsonPath("$.etapas[1].codigo").value("SEGURIDAD"))
                .andExpect(jsonPath("$.etapas[1].totalPasos").value(1))
                .andExpect(jsonPath("$.etapas[2].codigo").value("CIERRE"))
                .andExpect(jsonPath("$.etapas[2].totalPasos").value(1))
                // ROOT es de tipo GRUPO pero no tiene padre -- no debe aparecer como etapa.
                .andExpect(jsonPath("$.etapas[?(@.codigo=='ROOT')]").isEmpty())
                // Ningun id numerico de wf_nodo debe aparecer en el cuerpo.
                .andExpect(jsonPath("$..id").doesNotExist());
    }

    @Test
    void estructuraDeInstanciaInexistenteDevuelve404() throws Exception {
        mockMvc.perform(get("/api/v1/onboarding/instancias/no-existe-esta-instancia/estructura"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("INSTANCE_NOT_FOUND"));
    }

    @Test
    void nodoEquivocadoDevuelve409() throws Exception {
        String instanciaId = crearInstancia(null);

        mockMvc.perform(post("/api/v1/onboarding/instancias/" + instanciaId + "/pasos/CODIGO_OTP")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"salida\":{\"codigo\":\"123456\"}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("INVALID_STEP"));
    }
}
