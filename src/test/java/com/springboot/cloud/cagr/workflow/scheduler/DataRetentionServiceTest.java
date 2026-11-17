package com.springboot.cloud.cagr.workflow.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.PrConsentimiento;
import com.springboot.cloud.cagr.workflow.domain.PrInstancia;
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.repository.PrConsentimientoRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaClaveRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;

/**
 * {@code DataRetentionService.purgarLoteInstancias} — ninguna operacion usa {@code REQUIRES_NEW},
 * asi que esta clase puede ser {@code @Transactional} (rollback automatico limpia todo, incluida
 * la publicacion de la v1).
 *
 * <p><b>Aislamiento frente a la base compartida (ver CLAUDE.md, "Aislamiento de tests frente a la
 * base compartida"):</b> {@code purgarLoteInstancias} escanea TODA la tabla buscando candidatas —
 * correcto para un job real, pero significa que su valor de retorno (cuantas filas proceso) nunca
 * es un numero exacto confiable en una base de desarrollo compartida: otra instancia terminal y
 * antigua dejada por una prueba manual lo infla. Por eso ningun assert aqui compara el retorno con
 * {@code isEqualTo(...)} salvo cuando es matematicamente imposible que otra fila interfiera (ver
 * el comentario en {@code unaInstanciaYaPurgadaNoSeReseleccionaEnUnaCorridaPosterior}). Cada test
 * verifica el efecto real sobre SU PROPIA instancia, por id.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class DataRetentionServiceTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Autowired
    private DataRetentionService dataRetentionService;

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @Autowired
    private PrNodoInstanciaRepository prNodoInstanciaRepository;

    @Autowired
    private PrInstanciaClaveRepository prInstanciaClaveRepository;

    @Autowired
    private PrConsentimientoRepository prConsentimientoRepository;

    @Autowired
    private CatalogService catalogService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void publicarVersionSembrada() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        WfFlujoVersion version = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        wfFlujoVersionRepository.saveAndFlush(version);
    }

    /** Crea una instancia, envia DATOS_CONTACTO (deja salida_json + pr_instancia_clave reales), la marca COMPLETADA. */
    private String crearInstanciaTerminalConDatos() throws Exception {
        InstanciaVista vista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        String instanciaId = vista.instanciaId();
        workflowEngine.enviarPaso(instanciaId, "DATOS_CONTACTO",
                objectMapper.readTree("{\"correo\":\"purgar@test.com\",\"indicativo\":\"+57\",\"telefono\":\"3005556677\"}"));

        PrInstancia instancia = prInstanciaRepository.findById(instanciaId).orElseThrow();
        instancia.setEstadoId(catalogService.idPorCodigo("ESTADOS_ONBOARDING", "COMPLETADA"));
        prInstanciaRepository.saveAndFlush(instancia);

        PrConsentimiento consentimiento = new PrConsentimiento();
        consentimiento.setInstancia(instancia);
        consentimiento.setFinalidadCodigo("BIOMETRIA");
        consentimiento.setOtorgado(true);
        consentimiento.setTextoVersion("v1");
        consentimiento.setTextoHash("a".repeat(64));
        prConsentimientoRepository.saveAndFlush(consentimiento);

        return instanciaId;
    }

    private void envejecerActualizadoEn(String instanciaId, int dias) {
        jdbcTemplate.update(
                "UPDATE pr_instancia SET actualizado_en = ? WHERE id = ?",
                LocalDateTime.now().minusDays(dias), instanciaId);
    }

    @Test
    void instanciaTerminalAntiguaQuedaSinDatosPersonalesPeroConservaLaFilaYElConsentimiento() throws Exception {
        String instanciaId = crearInstanciaTerminalConDatos();
        envejecerActualizadoEn(instanciaId, 100);

        int procesadas = dataRetentionService.purgarLoteInstancias(200, 90);

        // >= 1, no ==1: el lote escanea TODA la tabla: otra instancia terminal antigua ajena a
        // este test no debe hacer fallar esto -- lo que realmente se prueba es el estado de
        // instanciaId, verificado abajo.
        assertThat(procesadas).isGreaterThanOrEqualTo(1);

        PrInstancia instancia = prInstanciaRepository.findById(instanciaId).orElseThrow();
        assertThat(catalogService.codigoPorId(instancia.getEstadoId())).isEqualTo("COMPLETADA");
        assertThat(instancia.getFlujoVersion()).isNotNull();

        List<PrNodoInstancia> pasos = prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId);
        assertThat(pasos).isNotEmpty();
        assertThat(pasos).allSatisfy(p -> {
            assertThat(p.getSalidaJson()).isNull();
            assertThat(p.getEntradaJson()).isNull();
        });

        assertThat(prInstanciaClaveRepository.findByInstanciaId(instanciaId)).isEmpty();
        assertThat(prConsentimientoRepository.findByInstanciaIdOrderByRegistradoEnAsc(instanciaId)).hasSize(1);
    }

    @Test
    void instanciaTerminalRecienteNoSeToca() throws Exception {
        String instanciaId = crearInstanciaTerminalConDatos();
        // Sin envejecer actualizado_en: sigue "reciente".

        dataRetentionService.purgarLoteInstancias(200, 90);

        // No se afirma procesadas==0: el lote es global. Lo que realmente prueba "no se toco" es
        // que ESTA instancia conserva sus datos -- verificado abajo.
        List<PrNodoInstancia> pasos = prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId);
        assertThat(pasos).anySatisfy(p -> assertThat(p.getSalidaJson()).isNotNull());
        assertThat(prInstanciaClaveRepository.findByInstanciaId(instanciaId)).isNotEmpty();
    }

    @Test
    void unaInstanciaYaPurgadaNoSeReseleccionaEnUnaCorridaPosterior() throws Exception {
        String instanciaId = crearInstanciaTerminalConDatos();
        envejecerActualizadoEn(instanciaId, 100);

        int primeraCorrida = dataRetentionService.purgarLoteInstancias(200, 90);
        // >= 1, no ==1: mismo motivo que en los tests anteriores (lote global).
        assertThat(primeraCorrida).isGreaterThanOrEqualTo(1);

        // "No se reselecciona" no se prueba con procesadas==0 en la segunda corrida -- eso
        // seguiria siendo un conteo global, vulnerable a cualquier otra instancia terminal y
        // antigua en la base compartida. Se prueba de forma ESTRUCTURAL: seleccionarLoteParaPurgar
        // (ver PrInstanciaRepository) solo selecciona filas con EXISTS(pr_instancia_clave) OR
        // EXISTS(salida_json/entrada_json no nulo) -- tras la primera corrida, instanciaId ya no
        // cumple ninguna de las dos condiciones, asi que es IMPOSIBLE que la query la vuelva a
        // traer, sin importar que mas haya en la tabla.
        List<PrNodoInstancia> pasosTrasPrimeraCorrida = prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId);
        assertThat(pasosTrasPrimeraCorrida).allSatisfy(p -> {
            assertThat(p.getSalidaJson()).isNull();
            assertThat(p.getEntradaJson()).isNull();
        });
        assertThat(prInstanciaClaveRepository.findByInstanciaId(instanciaId)).isEmpty();

        dataRetentionService.purgarLoteInstancias(200, 90);

        // La segunda corrida es un no-op sobre ESTA instancia: sigue sin datos que purgar.
        List<PrNodoInstancia> pasosTrasSegundaCorrida = prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId);
        assertThat(pasosTrasSegundaCorrida).allSatisfy(p -> {
            assertThat(p.getSalidaJson()).isNull();
            assertThat(p.getEntradaJson()).isNull();
        });
        assertThat(prInstanciaClaveRepository.findByInstanciaId(instanciaId)).isEmpty();
    }
}
