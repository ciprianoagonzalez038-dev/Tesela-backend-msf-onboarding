package com.springboot.cloud.cagr.workflow.engine.action.handler;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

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
import com.springboot.cloud.cagr.workflow.domain.PrEventoToken;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.action.ActionContext;
import com.springboot.cloud.cagr.workflow.engine.action.ActionResult;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.engine.model.PasoResultado;
import com.springboot.cloud.cagr.workflow.repository.PrEventoTokenRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.testsupport.LogCapture;

/**
 * {@link OtpSendHandler} + {@link OtpVerifyHandler} disparados por el
 * motor real al avanzar a {@code CODIGO_OTP}. El codigo generado se
 * captura via {@link LogCapture} (nunca se persiste en claro). Los
 * escenarios de codigo incorrecto/maxIntentos se ejercitan reenviando el
 * mismo paso via {@code enviarPaso} (reusa la misma fila de
 * {@code pr_nodo_instancia}, incrementando {@code intentos} de verdad).
 * El escenario de "token consumido no se reutiliza" invoca
 * {@link OtpVerifyHandler} directamente una segunda vez, porque el motor
 * ya no deja reenviar el mismo paso una vez que avanzo.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class OtpHandlersTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";
    private static final Pattern PATRON_CODIGO = Pattern.compile("codigo='(\\d+)'");

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private OtpVerifyHandler otpVerifyHandler;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private WfNodoRepository wfNodoRepository;

    @Autowired
    private CatalogService catalogService;

    @Autowired
    private PrEventoTokenRepository prEventoTokenRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private WfFlujoVersion version;

    @BeforeEach
    void publicarVersionSembrada() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        version = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        wfFlujoVersionRepository.saveAndFlush(version);
    }

    /** Recorre DATOS_CONTACTO -> VALIDACION_CORREO -> evento externo -> CODIGO_OTP, capturando el codigo real. */
    private record InstanciaEnCodigoOtp(String instanciaId, Long nodoInstanciaId, String codigoReal) {
    }

    private InstanciaEnCodigoOtp avanzarHastaCodigoOtp() throws Exception {
        InstanciaVista instanciaVista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        String instanciaId = instanciaVista.instanciaId();

        JsonNode salidaContacto = objectMapper.readTree(
                "{\"correo\":\"juan.perez@example.com\",\"indicativo\":\"+57\",\"telefono\":\"3001234567\"}");
        PasoResultado resultadoContacto = workflowEngine.enviarPaso(instanciaId, "DATOS_CONTACTO", salidaContacto);
        Long nodoInstanciaValidacion = resultadoContacto.pasoSiguiente().nodoInstanciaId();

        // VALIDACION_CORREO (asincrono) nunca acepta enviarPaso — al llegar aqui (arriba) AL_ENTRAR
        // ya disparo el correo, dejando la fila PENDIENTE, ya esperando su evento externo (ver
        // CLAUDE.md, "Pasos asincronos vs pasos con espera"). completarEventoExterno funciona igual
        // desde PENDIENTE, sin necesitar un enviarPaso previo.
        String codigoReal;
        Long nodoInstanciaOtp;
        try (LogCapture captura = LogCapture.attach(OtpSendHandler.class)) {
            workflowEngine.completarEventoExterno(instanciaId, nodoInstanciaValidacion);
            codigoReal = captura.extraerPrimero(PATRON_CODIGO);
            nodoInstanciaOtp = workflowEngine.obtenerPasoActual(instanciaId).nodoInstanciaId();
        }

        return new InstanciaEnCodigoOtp(instanciaId, nodoInstanciaOtp, codigoReal);
    }

    @Test
    void codigoCorrectoVerificaYConsumeElToken() throws Exception {
        InstanciaEnCodigoOtp ctx = avanzarHastaCodigoOtp();

        PasoResultado resultado = workflowEngine.enviarPaso(
                ctx.instanciaId(), "CODIGO_OTP", objectMapper.readTree("{\"codigo\":\"" + ctx.codigoReal() + "\"}"));

        assertThat(resultado.estado()).isEqualTo(PasoResultado.Estado.AVANZA);
        assertThat(resultado.pasoSiguiente().codigoNodo()).isEqualTo("CONSENTIMIENTO_BIOMETRICO");

        List<PrEventoToken> tokens = prEventoTokenRepository
                .findByNodoInstanciaIdAndPropositoOrderByCreadoEnDesc(ctx.nodoInstanciaId(), "OTP");
        assertThat(tokens).isNotEmpty();
        assertThat(tokens.get(0).getConsumidoEn()).isNotNull();
    }

    @Test
    void codigoIncorrectoTresVecesYLuegoSuperaMaxIntentos() throws Exception {
        InstanciaEnCodigoOtp ctx = avanzarHastaCodigoOtp();
        String codigoIncorrecto = "0".repeat(6).equals(ctx.codigoReal()) ? "111111" : "000000";

        for (int intento = 1; intento <= 3; intento++) {
            PasoResultado resultado = workflowEngine.enviarPaso(
                    ctx.instanciaId(), "CODIGO_OTP", objectMapper.readTree("{\"codigo\":\"" + codigoIncorrecto + "\"}"));
            assertThat(resultado.estado()).as("intento %d", intento).isEqualTo(PasoResultado.Estado.FALLIDO);
            assertThat(resultado.errorCodigo()).as("intento %d", intento).isEqualTo("OTP_CODIGO_INCORRECTO");
        }

        PasoResultado cuartoIntento = workflowEngine.enviarPaso(
                ctx.instanciaId(), "CODIGO_OTP", objectMapper.readTree("{\"codigo\":\"" + codigoIncorrecto + "\"}"));
        assertThat(cuartoIntento.estado()).isEqualTo(PasoResultado.Estado.FALLIDO);
        assertThat(cuartoIntento.errorCodigo()).isEqualTo("OTP_MAX_INTENTOS_SUPERADO");
    }

    @Test
    void tokenVencidoFallaConCodigoDistintivo() throws Exception {
        InstanciaEnCodigoOtp ctx = avanzarHastaCodigoOtp();

        List<PrEventoToken> tokens = prEventoTokenRepository
                .findByNodoInstanciaIdAndPropositoOrderByCreadoEnDesc(ctx.nodoInstanciaId(), "OTP");
        PrEventoToken token = tokens.get(0);
        token.setExpiraEn(LocalDateTime.now().minusMinutes(1));
        prEventoTokenRepository.saveAndFlush(token);

        PasoResultado resultado = workflowEngine.enviarPaso(
                ctx.instanciaId(), "CODIGO_OTP", objectMapper.readTree("{\"codigo\":\"" + ctx.codigoReal() + "\"}"));

        assertThat(resultado.estado()).isEqualTo(PasoResultado.Estado.FALLIDO);
        assertThat(resultado.errorCodigo()).isEqualTo("OTP_VENCIDO");
    }

    @Test
    void unTokenYaConsumidoNoSeReutiliza() throws Exception {
        InstanciaEnCodigoOtp ctx = avanzarHastaCodigoOtp();

        PasoResultado primeraVerificacion = workflowEngine.enviarPaso(
                ctx.instanciaId(), "CODIGO_OTP", objectMapper.readTree("{\"codigo\":\"" + ctx.codigoReal() + "\"}"));
        assertThat(primeraVerificacion.estado()).isEqualTo(PasoResultado.Estado.AVANZA);

        // El motor ya no permite reenviar CODIGO_OTP (la instancia avanzo) — se invoca el
        // handler directo, con el mismo nodo/nodoInstancia, para confirmar que el token
        // consumido ya no aparece como vigente.
        WfNodo nodoCodigoOtp = wfNodoRepository.findByFlujoVersionIdAndCodigo(version.getId(), "CODIGO_OTP").orElseThrow();
        JsonNode salidaReintento = objectMapper.readTree("{\"codigo\":\"" + ctx.codigoReal() + "\"}");
        JsonNode vacio = objectMapper.createObjectNode();
        ActionContext ctxReintento = new ActionContext(
                ctx.instanciaId(), ctx.nodoInstanciaId(), nodoCodigoOtp, objectMapper.readTree("{\"maxIntentos\":3}"),
                salidaReintento, Map.of(), vacio);

        ActionResult resultadoReintento = otpVerifyHandler.execute(ctxReintento);

        assertThat(resultadoReintento.esFallo()).isTrue();
        assertThat(resultadoReintento.errorCodigo()).isEqualTo("OTP_NO_SOLICITADO");
    }
}
