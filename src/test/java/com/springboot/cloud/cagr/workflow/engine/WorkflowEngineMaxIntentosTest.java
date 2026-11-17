package com.springboot.cloud.cagr.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.engine.model.PasoResultado;
import com.springboot.cloud.cagr.workflow.exception.MaxIntentosExcedidoException;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;

/**
 * Tope duro de intentos por paso (ver CLAUDE.md, "Desborde del contador de intentos") —
 * defensa en profundidad complementaria al rechazo de reenvio asincrono
 * ({@link WorkflowEngineAsyncStepTest}): cubre nodos SINCRONOS reenviados (p.ej. tras un
 * FALLIDO), que no pasan por {@code StepAwaitingExternalEventException}. En vez de reenviar
 * DATOS_CONTACTO cientos de veces (imposible ademas: tras el primer envio exitoso deja de ser
 * el nodo vigente), fija {@code intentos} directamente vía repositorio — mismo mecanismo que el
 * incidente real dejo en la base de datos.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class WorkflowEngineMaxIntentosTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";
    private static final String PAYLOAD_DATOS_CONTACTO =
            "{\"correo\":\"cap@test.com\",\"indicativo\":\"+57\",\"telefono\":\"3000000000\"}";

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private PrNodoInstanciaRepository prNodoInstanciaRepository;

    @Autowired
    private CatalogService catalogService;

    @Autowired
    private WorkflowStepProperties workflowStepProperties;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void publicarVersionSembrada() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        WfFlujoVersion version = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        wfFlujoVersionRepository.saveAndFlush(version);
    }

    private PrNodoInstancia filaVigenteDatosContacto(String instanciaId) {
        return prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId).stream()
                .filter(f -> "DATOS_CONTACTO".equals(f.getNodo().getCodigo()))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void alTopeMenosUnoElEnvioProcesaYLlegaExactoAlTope() throws Exception {
        InstanciaVista vista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        PrNodoInstancia fila = filaVigenteDatosContacto(vista.instanciaId());
        int tope = workflowStepProperties.getMaxIntentos();
        fila.setIntentos(tope - 1);
        prNodoInstanciaRepository.saveAndFlush(fila);

        PasoResultado resultado = workflowEngine.enviarPaso(
                vista.instanciaId(), "DATOS_CONTACTO", objectMapper.readTree(PAYLOAD_DATOS_CONTACTO));

        assertThat(resultado.estado()).isIn(PasoResultado.Estado.AVANZA, PasoResultado.Estado.SUSPENDIDO);
        PrNodoInstancia recargada = prNodoInstanciaRepository.findById(fila.getId()).orElseThrow();
        assertThat(recargada.getIntentos()).isEqualTo(tope);
    }

    @Test
    void alTopeElEnvioEsRechazadoYNoIncrementaIntentos() throws Exception {
        InstanciaVista vista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        PrNodoInstancia fila = filaVigenteDatosContacto(vista.instanciaId());
        int tope = workflowStepProperties.getMaxIntentos();
        fila.setIntentos(tope);
        prNodoInstanciaRepository.saveAndFlush(fila);

        assertThatThrownBy(() -> workflowEngine.enviarPaso(
                        vista.instanciaId(), "DATOS_CONTACTO", objectMapper.readTree(PAYLOAD_DATOS_CONTACTO)))
                .isInstanceOf(MaxIntentosExcedidoException.class)
                .satisfies(e -> assertThat(((MaxIntentosExcedidoException) e).getErrorCodigo())
                        .isEqualTo("LIMITE_INTENTOS_EXCEDIDO"));

        PrNodoInstancia recargada = prNodoInstanciaRepository.findById(fila.getId()).orElseThrow();
        assertThat(recargada.getIntentos()).isEqualTo(tope);
    }
}
