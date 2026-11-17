package com.springboot.cloud.cagr.workflow.engine.action.handler;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.PrEventoToken;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.engine.model.PasoResultado;
import com.springboot.cloud.cagr.workflow.engine.model.ReintentoResultado;
import com.springboot.cloud.cagr.workflow.repository.PrEventoTokenRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;

import jakarta.persistence.EntityManager;

/**
 * Cooldown/maxReenvios de {@link EmailValidationSendHandler} (ver CLAUDE.md, "Cooldown de reenvio
 * de correo de validacion") — antes de este fix, el enlace de validacion se podia reenviar sin
 * limite alguno. Cubre tambien la invalidacion de tokens anteriores al emitir uno nuevo (ver
 * CLAUDE.md, "Tokens de correo no se invalidan al reenviar").
 *
 * <p>{@code @Transactional}: ningun metodo tocado usa {@code REQUIRES_NEW}, asi que el rollback
 * automático limpia la publicación de la v1 y todo lo creado.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class EmailValidationSendHandlerTest {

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
    private PrEventoTokenRepository prEventoTokenRepository;

    @Autowired
    private EntityManager entityManager;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void publicarVersionSembrada() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        WfFlujoVersion version = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        wfFlujoVersionRepository.saveAndFlush(version);
    }

    /** Crea una instancia y la avanza hasta VALIDACION_CORREO — AL_ENTRAR ya emitio el primer token. */
    private InstanciaEnValidacionCorreo crearInstanciaEnValidacionCorreo() throws Exception {
        InstanciaVista vista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        PasoResultado resultado = workflowEngine.enviarPaso(vista.instanciaId(), "DATOS_CONTACTO",
                objectMapper.readTree("{\"correo\":\"cooldown@test.com\",\"indicativo\":\"+57\",\"telefono\":\"3009998877\"}"));
        return new InstanciaEnValidacionCorreo(vista.instanciaId(), resultado.pasoSiguiente().nodoInstanciaId());
    }

    private record InstanciaEnValidacionCorreo(String instanciaId, Long nodoInstanciaId) {
    }

    private List<PrEventoToken> tokensDeValidacion(Long nodoInstanciaId) {
        return prEventoTokenRepository
                .findByNodoInstanciaIdAndPropositoOrderByCreadoEnDesc(nodoInstanciaId, "VALIDACION_CORREO");
    }

    @Test
    void reenvioInmediatoQuedaEnCooldownYNoGeneraTokenNuevo() throws Exception {
        InstanciaEnValidacionCorreo ctx = crearInstanciaEnValidacionCorreo();
        // creado_en es DEFAULT CURRENT_TIMESTAMP(6) (lo escribe MySQL, no Java, ver
        // PrEventoToken) -- sin este flush+clear, el token recien creado sigue en el contexto de
        // persistencia con creado_en=null (Hibernate no lo refresca solo), y el chequeo de
        // cooldown lo trataria como "sin fecha" en vez de "recien emitido".
        entityManager.flush();
        entityManager.clear();
        List<PrEventoToken> tokensTrasPrimerEnvio = tokensDeValidacion(ctx.nodoInstanciaId());
        assertThat(tokensTrasPrimerEnvio).hasSize(1);
        assertThat(tokensTrasPrimerEnvio.get(0).getCreadoEn()).isNotNull();

        ReintentoResultado resultado = workflowEngine.reintentarPaso(ctx.instanciaId(), "VALIDACION_CORREO");

        assertThat(resultado.exito()).isFalse();
        assertThat(resultado.errorCodigo()).isEqualTo("EMAIL_COOLDOWN_ACTIVO");
        assertThat(resultado.retryAfterSegundos()).isNotNull().isGreaterThan(0);
        assertThat(tokensDeValidacion(ctx.nodoInstanciaId())).hasSize(1);
    }

    @Test
    void tokenAnteriorQuedaInvalidadoTrasUnReenvioExitoso() throws Exception {
        InstanciaEnValidacionCorreo ctx = crearInstanciaEnValidacionCorreo();
        PrEventoToken primerToken = tokensDeValidacion(ctx.nodoInstanciaId()).get(0);
        assertThat(primerToken.getConsumidoEn()).isNull();

        // Retrocede creado_en del primer token para esquivar el cooldown y poder reenviar de verdad.
        forzarCreadoEnEnElPasado(primerToken.getId());

        ReintentoResultado resultado = workflowEngine.reintentarPaso(ctx.instanciaId(), "VALIDACION_CORREO");

        assertThat(resultado.exito()).isTrue();
        List<PrEventoToken> tokensTrasSegundoEnvio = tokensDeValidacion(ctx.nodoInstanciaId());
        assertThat(tokensTrasSegundoEnvio).hasSize(2);

        PrEventoToken primerTokenActualizado = tokensTrasSegundoEnvio.stream()
                .filter(t -> t.getId().equals(primerToken.getId()))
                .findFirst().orElseThrow();
        assertThat(primerTokenActualizado.getConsumidoEn())
                .as("el token anterior debe quedar invalidado (consumido_en no nulo) al emitirse uno nuevo")
                .isNotNull();

        PrEventoToken tokenNuevo = tokensTrasSegundoEnvio.stream()
                .filter(t -> !t.getId().equals(primerToken.getId()))
                .findFirst().orElseThrow();
        assertThat(tokenNuevo.getConsumidoEn()).isNull();
    }

    @Test
    void superarMaxReenviosEsRechazado() throws Exception {
        InstanciaEnValidacionCorreo ctx = crearInstanciaEnValidacionCorreo();
        // maxReenvios por defecto = 3. Ya hay 1 token (AL_ENTRAR); 2 reenvios exitosos mas
        // alcanzan el limite; el 3er reenvio debe rechazarse.
        forzarCreadoEnEnElPasado(tokensDeValidacion(ctx.nodoInstanciaId()).get(0).getId());
        assertThat(workflowEngine.reintentarPaso(ctx.instanciaId(), "VALIDACION_CORREO").exito()).isTrue();

        forzarCreadoEnEnElPasado(tokensDeValidacion(ctx.nodoInstanciaId()).get(0).getId());
        assertThat(workflowEngine.reintentarPaso(ctx.instanciaId(), "VALIDACION_CORREO").exito()).isTrue();
        assertThat(tokensDeValidacion(ctx.nodoInstanciaId())).hasSize(3);

        forzarCreadoEnEnElPasado(tokensDeValidacion(ctx.nodoInstanciaId()).get(0).getId());
        ReintentoResultado resultado = workflowEngine.reintentarPaso(ctx.instanciaId(), "VALIDACION_CORREO");

        assertThat(resultado.exito()).isFalse();
        assertThat(resultado.errorCodigo()).isEqualTo("EMAIL_MAX_REENVIOS_SUPERADO");
        assertThat(tokensDeValidacion(ctx.nodoInstanciaId())).hasSize(3);
    }

    /**
     * {@code creado_en} es {@code DEFAULT CURRENT_TIMESTAMP(6)} (no editable desde Java, ver
     * {@code PrEventoToken}) — se retrocede por SQL nativo para poder probar "fuera de cooldown"
     * sin depender de un {@code Thread.sleep}.
     */
    private void forzarCreadoEnEnElPasado(String tokenId) {
        entityManager.createNativeQuery("UPDATE pr_evento_token SET creado_en = ? WHERE id = ?")
                .setParameter(1, LocalDateTime.now().minusMinutes(5))
                .setParameter(2, tokenId)
                .executeUpdate();
        entityManager.clear();
    }
}
