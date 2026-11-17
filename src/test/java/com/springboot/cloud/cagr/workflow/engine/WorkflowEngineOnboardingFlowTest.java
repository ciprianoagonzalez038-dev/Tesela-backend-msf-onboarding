package com.springboot.cloud.cagr.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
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
import com.springboot.cloud.cagr.workflow.domain.PrConsentimiento;
import com.springboot.cloud.cagr.workflow.domain.PrConsolidacion;
import com.springboot.cloud.cagr.workflow.domain.PrEventoToken;
import com.springboot.cloud.cagr.workflow.domain.PrInstancia;
import com.springboot.cloud.cagr.workflow.domain.PrInstanciaClave;
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.engine.action.handler.OtpSendHandler;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.engine.model.PasoResultado;
import com.springboot.cloud.cagr.workflow.engine.model.PasoVista;
import com.springboot.cloud.cagr.workflow.repository.PrConsentimientoRepository;
import com.springboot.cloud.cagr.workflow.repository.PrConsolidacionRepository;
import com.springboot.cloud.cagr.workflow.repository.PrEventoTokenRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaClaveRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.testsupport.LogCapture;

/**
 * Recorre el flujo ONBOARDING v1 sembrado (ver CLAUDE.md, "Flujo ONBOARDING
 * v1") de punta a punta contra la base de datos real, a traves del motor
 * genérico y con las 7 implementaciones REALES de {@code StepActionHandler}
 * (ver {@code engine.action.handler}), descubiertas por el mismo
 * {@code @ComponentScan} que arma este contexto. El codigo OTP real se
 * captura con {@link LogCapture} (nunca se persiste en claro, ver
 * {@code OtpSendHandler}).
 *
 * <p>{@code @Transactional}: toda la prueba —incluido el {@code @BeforeEach}
 * que publica la version— corre en una sola transaccion que hace rollback
 * al terminar. No se modifica el seed de forma permanente.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class WorkflowEngineOnboardingFlowTest {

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

    @Autowired
    private PrInstanciaClaveRepository prInstanciaClaveRepository;

    @Autowired
    private PrEventoTokenRepository prEventoTokenRepository;

    @Autowired
    private PrConsentimientoRepository prConsentimientoRepository;

    @Autowired
    private PrConsolidacionRepository prConsolidacionRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** El seed deja la v1 en BORRADOR; el motor solo ejecuta versiones PUBLICADA. */
    @BeforeEach
    void publicarVersionSembrada() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        WfFlujoVersion version = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        wfFlujoVersionRepository.saveAndFlush(version);
    }

    @Test
    void recorreElFlujoOnboardingCompletoDePuntaAPunta() throws Exception {
        // 2. crear instancia
        InstanciaVista instanciaVista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        String instanciaId = instanciaVista.instanciaId();

        // 3. paso actual = DATOS_CONTACTO
        assertThat(instanciaVista.pasoActual().codigoNodo()).isEqualTo("DATOS_CONTACTO");

        // 3. enviar salida valida de DATOS_CONTACTO -> avanza a VALIDACION_CORREO
        // schema_salida exige "correo" formato email (sin espacios) y "telefono" solo digitos
        // (pattern "^[0-9]{7,15}$"); se usa mayusculas mixtas en el correo, sin romper el
        // formato, para seguir cubriendo la normalizacion a minusculas de claves_identidad.
        String correoConMayusculas = "Juan.Perez@Example.com";
        String telefonoValido = "3001234567";
        JsonNode salidaContacto = objectMapper.readTree(
                "{\"correo\":\"" + correoConMayusculas.replace("\"", "\\\"") + "\","
                        + "\"indicativo\":\"+57\",\"telefono\":\"" + telefonoValido + "\"}");
        PasoResultado resultadoContacto = workflowEngine.enviarPaso(instanciaId, "DATOS_CONTACTO", salidaContacto);
        assertThat(resultadoContacto.estado()).isEqualTo(PasoResultado.Estado.AVANZA);
        assertThat(resultadoContacto.pasoSiguiente().codigoNodo()).isEqualTo("VALIDACION_CORREO");
        // mapeo_entrada de VALIDACION_CORREO ("destino": "$.contacto.correo") resuelto
        // contra el documento fusionado por target_path — confirma la decision de diseño
        // del "contexto acumulado" documentada en CLAUDE.md.
        assertThat(resultadoContacto.pasoSiguiente().entradaJson().get("destino").asText())
                .isEqualTo(correoConMayusculas);

        // 4. VALIDACION_CORREO es asincrono: AL_ENTRAR ya disparo el correo al llegar aqui (paso
        // 3, arriba) — la fila queda PENDIENTE, ya esperando su evento externo. Un nodo asincrono
        // NUNCA acepta enviarPaso (ver CLAUDE.md, "Pasos asincronos vs pasos con espera"); el
        // recorrido correcto es: llegar, esperar, avanzar por completarEventoExterno. Se resuelve
        // el id de la fila por consulta directa, no via un enviarPaso que ya no tiene sentido aqui.
        PasoVista pasoActualTrasLlegar = workflowEngine.obtenerPasoActual(instanciaId);
        assertThat(pasoActualTrasLlegar.codigoNodo()).isEqualTo("VALIDACION_CORREO");

        // 5. completarEventoExterno (link de correo) -> avanza a CODIGO_OTP. OTP_SEND (AL_ENTRAR)
        // genera el codigo real y solo persiste su hash — se captura del log (unico lugar donde
        // aparece en claro, a proposito para pruebas manuales) para poder enviarlo despues.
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
        PasoVista pasoTrasEvento = workflowEngine.obtenerPasoActual(instanciaId);
        assertThat(pasoTrasEvento.codigoNodo()).isEqualTo("CODIGO_OTP");
        // mapeo_entrada de CODIGO_OTP resuelto contra el mismo documento fusionado
        assertThat(pasoTrasEvento.entradaJson().get("destino").asText()).isEqualTo(telefonoValido);
        assertThat(pasoTrasEvento.entradaJson().get("indicativo").asText()).isEqualTo("+57");

        // 6. CODIGO_OTP -> CONSENTIMIENTO_BIOMETRICO (OTP_VERIFY, AL_ENVIAR, contra el codigo real)
        PasoResultado resultadoOtp = workflowEngine.enviarPaso(
                instanciaId, "CODIGO_OTP", objectMapper.readTree("{\"codigo\":\"" + codigoOtpReal + "\"}"));
        assertThat(resultadoOtp.estado()).isEqualTo(PasoResultado.Estado.AVANZA);
        assertThat(resultadoOtp.pasoSiguiente().codigoNodo()).isEqualTo("CONSENTIMIENTO_BIOMETRICO");

        // 7. CONSENTIMIENTO_BIOMETRICO -> BIENVENIDA
        PasoResultado resultadoConsentimiento = workflowEngine.enviarPaso(
                instanciaId, "CONSENTIMIENTO_BIOMETRICO", objectMapper.readTree("{\"otorgado\":true}"));
        assertThat(resultadoConsentimiento.estado()).isEqualTo(PasoResultado.Estado.AVANZA);
        assertThat(resultadoConsentimiento.pasoSiguiente().codigoNodo()).isEqualTo("BIENVENIDA");

        // 8. BIENVENIDA -> instancia COMPLETADA
        PasoResultado resultadoBienvenida =
                workflowEngine.enviarPaso(instanciaId, "BIENVENIDA", objectMapper.createObjectNode());
        assertThat(resultadoBienvenida.estado()).isEqualTo(PasoResultado.Estado.INSTANCIA_COMPLETADA);

        PrInstancia instanciaFinal = prInstanciaRepository.findById(instanciaId).orElseThrow();
        assertThat(instanciaFinal.getCompletadoEn()).isNotNull();

        // 9. pr_instancia_clave: CORREO y TELEFONO, normalizados
        List<PrInstanciaClave> claves = prInstanciaClaveRepository.findByInstanciaId(instanciaId);
        assertThat(claves).hasSize(2);
        assertThat(claves)
                .extracting(PrInstanciaClave::getClaveTipo)
                .containsExactlyInAnyOrder("CORREO", "TELEFONO");
        assertThat(claves.stream().filter(c -> c.getClaveTipo().equals("CORREO")).findFirst().orElseThrow().getClaveValor())
                .isEqualTo("juan.perez@example.com");
        assertThat(claves.stream().filter(c -> c.getClaveTipo().equals("TELEFONO")).findFirst().orElseThrow().getClaveValor())
                .isEqualTo("3001234567");

        // 10. una fila de pr_nodo_instancia por cada uno de los 5 PASO ejecutados
        List<PrNodoInstancia> nodosInstancia = prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId);
        assertThat(nodosInstancia).hasSize(5);
        assertThat(nodosInstancia)
                .extracting(ni -> ni.getNodo().getCodigo())
                .containsExactly("DATOS_CONTACTO", "VALIDACION_CORREO", "CODIGO_OTP", "CONSENTIMIENTO_BIOMETRICO", "BIENVENIDA");
        String completadoCodigo = CatalogCodes.COMPLETADO;
        assertThat(nodosInstancia)
                .allSatisfy(ni -> assertThat(catalogService.codigoPorId(ni.getEstadoId())).isEqualTo(completadoCodigo));

        // 11. despacho por configuracion: cada handler dejo su efecto observable esperado —
        // reemplaza la asercion de orden que antes daban los stubs de prueba (ver
        // TestActionHandlersConfig, retirado: los 7 handlers ahora son reales).
        List<PrEventoToken> tokensValidacion = prEventoTokenRepository
                .findByNodoInstanciaIdAndPropositoOrderByCreadoEnDesc(nodoInstanciaValidacionId, "VALIDACION_CORREO");
        assertThat(tokensValidacion).as("EMAIL_VALIDATION_SEND debio crear un pr_evento_token").hasSize(1);

        List<PrConsentimiento> consentimientos = prConsentimientoRepository.findByInstanciaIdOrderByRegistradoEnAsc(instanciaId);
        assertThat(consentimientos).as("CONSENT_RECORD debio registrar el consentimiento").hasSize(1);
        assertThat(consentimientos.get(0).getFinalidadCodigo()).isEqualTo("BIOMETRIA");
        assertThat(consentimientos.get(0).getOtorgado()).isTrue();

        // PROCESS_CONSOLIDATE ya no solo prepara el payload y lo deja PENDIENTE: invoca
        // ConsolidationService.consolidar, que ensambla, tipa/valida y entrega a OnboardingConsolidator
        // (todavia sin la llamada real a ms-usuario, ver su propio TODO) — con un payload valido la
        // fila queda COMPLETADA.
        PrConsolidacion consolidacion = prConsolidacionRepository.findByInstanciaId(instanciaId).orElseThrow();
        assertThat(catalogService.codigoPorId(consolidacion.getEstadoId())).isEqualTo(CatalogCodes.COMPLETADA);
        JsonNode payloadConsolidado = objectMapper.readTree(consolidacion.getPayloadConsolidado());
        assertThat(payloadConsolidado.has("contacto")).as("PROCESS_CONSOLIDATE debio fusionar target_path=$.contacto").isTrue();
        assertThat(payloadConsolidado.has("seguridad")).as("PROCESS_CONSOLIDATE debio fusionar target_path=$.seguridad").isTrue();
    }

    @Test
    void enviarPasoConPayloadInvalidoNoPersisteSalidaNiConsumeElPaso() throws Exception {
        InstanciaVista instanciaVista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        String instanciaId = instanciaVista.instanciaId();
        Long nodoInstanciaId = instanciaVista.pasoActual().nodoInstanciaId();

        // Falta "telefono", que DATOS_CONTACTO.schema_salida declara required.
        JsonNode salidaInvalida = objectMapper.readTree("{\"correo\":\"correo@valido.com\",\"indicativo\":\"+57\"}");

        PasoResultado resultado = workflowEngine.enviarPaso(instanciaId, "DATOS_CONTACTO", salidaInvalida);

        assertThat(resultado.estado()).isEqualTo(PasoResultado.Estado.SCHEMA_INVALIDO);
        assertThat(resultado.erroresSchema()).isNotEmpty();
        assertThat(resultado.erroresSchema())
                .anySatisfy(e -> assertThat(e.codigo()).isEqualTo("REQUIRED"));

        // Nada de lo enviado se persistio, y el intento fallido si se conto.
        PrNodoInstancia nodoInstancia = prNodoInstanciaRepository.findById(nodoInstanciaId).orElseThrow();
        assertThat(nodoInstancia.getSalidaJson()).isNull();
        assertThat(nodoInstancia.getSecuencia()).isEqualTo((short) 1);
        assertThat(nodoInstancia.getIntentos()).isEqualTo(1);
        assertThat(catalogService.codigoPorId(nodoInstancia.getEstadoId())).isEqualTo(CatalogCodes.PENDIENTE);

        // El paso actual sigue siendo el mismo — no avanzo.
        PasoVista pasoActual = workflowEngine.obtenerPasoActual(instanciaId);
        assertThat(pasoActual.codigoNodo()).isEqualTo("DATOS_CONTACTO");
    }
}
