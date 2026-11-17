package com.springboot.cloud.cagr.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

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
import com.springboot.cloud.cagr.workflow.domain.PrInstancia;
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.engine.model.LoteProcesadoResultado;
import com.springboot.cloud.cagr.workflow.engine.model.PasoResultado;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;

/**
 * {@code WorkflowEngine.expirarLoteInstanciasVencidas}/{@code expirarLotePasosVencidos}
 * (jobs 1 y 2) probados directamente. Ninguno de los dos usa {@code REQUIRES_NEW}, asi que a
 * diferencia de {@code ConsolidationServiceTest} esta clase SI puede ser {@code @Transactional} —
 * rollback automatico limpia tanto la publicacion de la v1 como todas las instancias creadas, sin
 * necesidad de revertir nada explicitamente en {@code @AfterEach}.
 *
 * <p><b>Aislamiento frente a la base compartida (ver CLAUDE.md, "Aislamiento de tests frente a la
 * base compartida"):</b> {@code expirarLoteInstanciasVencidas}/{@code expirarLotePasosVencidos}
 * escanean TODA la tabla buscando filas vencidas — es el comportamiento correcto para un job real,
 * pero significa que {@code LoteProcesadoResultado.procesadas()} nunca es un numero exacto
 * confiable en una base de desarrollo compartida: cualquier fila vencida dejada por una prueba
 * manual (curl, Postman, otra sesion) infla el conteo. Por eso NINGUN assert aqui compara
 * {@code procesadas()} con {@code isEqualTo(...)} — el rollback de {@code @Transactional} limpia
 * lo que ESTE test agrega, pero no lo que ya estaba antes de que el test empezara. Cada test
 * verifica el efecto real sobre SU PROPIA instancia/paso (por id, con
 * {@code prInstanciaRepository.findById(...)}/{@code prNodoInstanciaRepository.findById(...)}) —
 * esa es la asercion que realmente prueba el comportamiento, no el conteo global del lote.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class WorkflowEngineExpiracionTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";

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
    private CatalogService catalogService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void publicarVersionSembrada() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        WfFlujoVersion version = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        wfFlujoVersionRepository.saveAndFlush(version);
    }

    private String crearInstancia() {
        InstanciaVista vista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        return vista.instanciaId();
    }

    @Test
    void instanciaConExpiraEnVencidoPasaAExpiradaYUnaVigenteNoSeToca() {
        String instanciaVencidaId = crearInstancia();
        PrInstancia vencida = prInstanciaRepository.findById(instanciaVencidaId).orElseThrow();
        vencida.setExpiraEn(LocalDateTime.now().minusHours(1));
        prInstanciaRepository.saveAndFlush(vencida);

        String instanciaVigenteId = crearInstancia();

        LoteProcesadoResultado resultado = workflowEngine.expirarLoteInstanciasVencidas(200);

        // >= 1, no ==1: el lote escanea TODA la tabla, asi que otra fila vencida ajena a este
        // test (dejada por una prueba manual en la base compartida) no debe hacer fallar esto —
        // lo que realmente se prueba es el estado de instanciaVencidaId, abajo.
        assertThat(resultado.procesadas()).isGreaterThanOrEqualTo(1);
        assertThat(catalogService.codigoPorId(
                prInstanciaRepository.findById(instanciaVencidaId).orElseThrow().getEstadoId()))
                .isEqualTo("EXPIRADA");
        // No se toco ningun paso: estado sigue INICIAL (DATOS_CONTACTO.estado_entrada_id es NULL
        // en el seed, asi que crear la instancia no lo cambia hasta que se envie el primer paso).
        assertThat(catalogService.codigoPorId(
                prInstanciaRepository.findById(instanciaVigenteId).orElseThrow().getEstadoId()))
                .isEqualTo("INICIAL");
    }

    @Test
    void instanciaEnEstadoTerminalConExpiraEnVencidoNoSeToca() {
        String instanciaId = crearInstancia();
        PrInstancia instancia = prInstanciaRepository.findById(instanciaId).orElseThrow();
        instancia.setExpiraEn(LocalDateTime.now().minusHours(1));
        instancia.setEstadoId(catalogService.idPorCodigo("ESTADOS_ONBOARDING", "COMPLETADA"));
        prInstanciaRepository.saveAndFlush(instancia);

        workflowEngine.expirarLoteInstanciasVencidas(200);

        // No se afirma resultado.procesadas()==0: el lote es global y otra fila vencida ajena a
        // este test podria hacerlo > 0 legitimamente. Lo que realmente prueba "no se toco" es que
        // ESTA instancia (terminal) sigue en COMPLETADA — verificado abajo.
        assertThat(catalogService.codigoPorId(
                prInstanciaRepository.findById(instanciaId).orElseThrow().getEstadoId()))
                .isEqualTo("COMPLETADA");
    }

    @Test
    void pasoAsincronoConExpiraEnVencidoPasaAFallidoConTimeoutYLaInstanciaSigueActiva() throws Exception {
        String instanciaId = crearInstancia();
        PasoResultado resultado = workflowEngine.enviarPaso(instanciaId, "DATOS_CONTACTO",
                objectMapper.readTree("{\"correo\":\"expira@test.com\",\"indicativo\":\"+57\",\"telefono\":\"3001112233\"}"));
        assertThat(resultado.estado()).isEqualTo(PasoResultado.Estado.AVANZA);
        assertThat(resultado.pasoSiguiente().codigoNodo()).isEqualTo("VALIDACION_CORREO");
        Long nodoInstanciaId = resultado.pasoSiguiente().nodoInstanciaId();

        PrNodoInstancia nodoInstancia = prNodoInstanciaRepository.findById(nodoInstanciaId).orElseThrow();
        assertThat(nodoInstancia.getExpiraEn())
                .as("VALIDACION_CORREO tiene timeout_segundos sembrado; crearNodoInstanciaPendiente debe calcular expira_en")
                .isNotNull();
        nodoInstancia.setExpiraEn(LocalDateTime.now().minusMinutes(1));
        prNodoInstanciaRepository.saveAndFlush(nodoInstancia);

        LoteProcesadoResultado loteResultado = workflowEngine.expirarLotePasosVencidos(200);

        // >= 1, no ==1 -- mismo motivo que arriba: lote global sobre toda la tabla.
        assertThat(loteResultado.procesadas()).isGreaterThanOrEqualTo(1);
        PrNodoInstancia actualizado = prNodoInstanciaRepository.findById(nodoInstanciaId).orElseThrow();
        assertThat(catalogService.codigoPorId(actualizado.getEstadoId())).isEqualTo(CatalogCodes.FALLIDO);
        assertThat(actualizado.getErrorCodigo()).isEqualTo("TIMEOUT");

        // El job 2 NO toca la instancia — solo el paso. Tras completar DATOS_CONTACTO el motor ya
        // habia avanzado la instancia a VALIDACION_CORREO, cuyo estado_entrada_id es
        // CORREO_PENDIENTE_VALIDACION (sobreescribe el CONTACTO_REGISTRADO intermedio de
        // DATOS_CONTACTO en el mismo enviarPaso) — ese es el estado que debe seguir intacto.
        assertThat(catalogService.codigoPorId(
                prInstanciaRepository.findById(instanciaId).orElseThrow().getEstadoId()))
                .isEqualTo("CORREO_PENDIENTE_VALIDACION");
    }
}
