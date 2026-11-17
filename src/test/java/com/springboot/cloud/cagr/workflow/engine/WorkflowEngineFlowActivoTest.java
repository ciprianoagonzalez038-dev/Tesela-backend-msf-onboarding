package com.springboot.cloud.cagr.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import com.springboot.cloud.cagr.workflow.domain.PrInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.engine.action.handler.OtpSendHandler;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.engine.model.PasoResultado;
import com.springboot.cloud.cagr.workflow.exception.FlowInactiveException;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.testsupport.LogCapture;

/**
 * PRIORIDAD 1 de la API administrativa de flujos: verifica que {@code wf_flujo.activo} se
 * respeta donde importa (crear una instancia nueva) y en ningun otro lado (una instancia ya
 * en curso). Mismo patron de {@code @BeforeEach} que {@code WorkflowEngineOnboardingFlowTest}
 * (publica la v1 sembrada directo, no un clon: necesita los 7 {@code StepActionHandler} reales
 * conectados de punta a punta, igual que esa prueba) — todo dentro de {@code @Transactional},
 * revertido al terminar; {@code wf_flujo.activo} tambien se restaura en el rollback, nunca se
 * modifica de forma permanente.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class WorkflowEngineFlowActivoTest {

    private static final Pattern PATRON_CODIGO_OTP = Pattern.compile("codigo='(\\d+)'");
    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private CatalogService catalogService;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @Autowired
    private PrNodoInstanciaRepository prNodoInstanciaRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void publicarVersionSembrada() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        WfFlujoVersion version = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        wfFlujoVersionRepository.saveAndFlush(version);
    }

    @Test
    void desactivarElFlujoRechazaInstanciasNuevasPeroUnaEnCursoAvanzaYCompletaSinProblema() throws Exception {
        // 1. Crear una instancia MIENTRAS el flujo todavia esta activo.
        InstanciaVista instanciaVista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        String instanciaId = instanciaVista.instanciaId();
        assertThat(instanciaVista.pasoActual().codigoNodo()).isEqualTo("DATOS_CONTACTO");

        // 2. Desactivar el flujo.
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        flujo.setActivo(false);
        wfFlujoRepository.saveAndFlush(flujo);

        // 3. Una instancia NUEVA sobre el mismo flujo se rechaza con FlowInactiveException.
        assertThatThrownBy(() -> workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test-2", "device-test-2", "127.0.0.1", "JUnit")))
                .isInstanceOf(FlowInactiveException.class);

        // 4. La instancia YA creada en el paso 1 sigue avanzando sin problema -- mismo recorrido
        // que WorkflowEngineOnboardingFlowTest, con el flujo ya desactivado en todo momento.
        JsonNode salidaContacto = objectMapper.readTree(
                "{\"correo\":\"juan.perez@example.com\",\"indicativo\":\"+57\",\"telefono\":\"3001234567\"}");
        PasoResultado resultadoContacto = workflowEngine.enviarPaso(instanciaId, "DATOS_CONTACTO", salidaContacto);
        assertThat(resultadoContacto.estado()).isEqualTo(PasoResultado.Estado.AVANZA);
        assertThat(resultadoContacto.pasoSiguiente().codigoNodo()).isEqualTo("VALIDACION_CORREO");

        Long nodoInstanciaValidacionId = prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId).stream()
                .filter(ni -> "VALIDACION_CORREO".equals(ni.getNodo().getCodigo()))
                .findFirst()
                .orElseThrow()
                .getId();
        String codigoOtpReal;
        try (LogCapture captura = LogCapture.attach(OtpSendHandler.class)) {
            workflowEngine.completarEventoExterno(instanciaId, nodoInstanciaValidacionId);
            codigoOtpReal = captura.extraerPrimero(PATRON_CODIGO_OTP);
        }

        PasoResultado resultadoOtp = workflowEngine.enviarPaso(
                instanciaId, "CODIGO_OTP", objectMapper.readTree("{\"codigo\":\"" + codigoOtpReal + "\"}"));
        assertThat(resultadoOtp.estado()).isEqualTo(PasoResultado.Estado.AVANZA);
        assertThat(resultadoOtp.pasoSiguiente().codigoNodo()).isEqualTo("CONSENTIMIENTO_BIOMETRICO");

        PasoResultado resultadoConsentimiento = workflowEngine.enviarPaso(
                instanciaId, "CONSENTIMIENTO_BIOMETRICO", objectMapper.readTree("{\"otorgado\":true}"));
        assertThat(resultadoConsentimiento.estado()).isEqualTo(PasoResultado.Estado.AVANZA);
        assertThat(resultadoConsentimiento.pasoSiguiente().codigoNodo()).isEqualTo("BIENVENIDA");

        PasoResultado resultadoBienvenida =
                workflowEngine.enviarPaso(instanciaId, "BIENVENIDA", objectMapper.createObjectNode());
        assertThat(resultadoBienvenida.estado()).isEqualTo(PasoResultado.Estado.INSTANCIA_COMPLETADA);

        PrInstancia instanciaFinal = prInstanciaRepository.findById(instanciaId).orElseThrow();
        assertThat(instanciaFinal.getCompletadoEn()).as("la instancia debio completarse pese al flujo desactivado").isNotNull();

        // 5. El flujo sigue desactivado -- desactivar no se "deshizo" en el camino.
        assertThat(wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow().getActivo()).isFalse();
    }
}
