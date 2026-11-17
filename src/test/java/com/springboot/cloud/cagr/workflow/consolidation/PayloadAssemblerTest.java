package com.springboot.cloud.cagr.workflow.consolidation;

import static org.assertj.core.api.Assertions.assertThat;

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
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;

/**
 * {@link PayloadAssembler} probado en aislamiento: filas de
 * {@code pr_nodo_instancia} plantadas directamente (sin correr el flujo
 * completo por {@code enviarPaso}) para controlar exactamente el escenario
 * de fusion.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class PayloadAssemblerTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Autowired
    private PayloadAssembler payloadAssembler;

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private WfNodoRepository wfNodoRepository;

    @Autowired
    private PrNodoInstanciaRepository prNodoInstanciaRepository;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @Autowired
    private CatalogService catalogService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String instanciaId;
    private WfFlujoVersion version;

    @BeforeEach
    void prepararInstancia() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        // v1 especificamente, no "la mas alta" -- ver la misma nota en ConsolidationServiceTest.
        version = wfFlujoVersionRepository.findByFlujoIdAndVersion(flujo.getId(), 1).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        wfFlujoVersionRepository.saveAndFlush(version);

        InstanciaVista instanciaVista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        instanciaId = instanciaVista.instanciaId();
    }

    private PrNodoInstancia plantarFila(String codigoNodo, short secuencia, String estadoCodigo, String salidaJson)
            throws Exception {
        WfNodo nodo = wfNodoRepository.findByFlujoVersionIdAndCodigo(version.getId(), codigoNodo).orElseThrow();
        // crearInstancia() ya planta una fila PENDIENTE (secuencia=1) para el nodo de entrada
        // (DATOS_CONTACTO) — reusarla en vez de intentar insertar un duplicado que choca contra
        // uq_pr_nodo_instancia (instancia_id, nodo_id, secuencia).
        PrNodoInstancia fila = prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId).stream()
                .filter(f -> f.getNodo().getId().equals(nodo.getId()) && f.getSecuencia() == secuencia)
                .findFirst()
                .orElseGet(PrNodoInstancia::new);
        if (fila.getId() == null) {
            fila.setInstancia(prInstanciaRepository.getReferenceById(instanciaId));
            fila.setNodo(nodo);
            fila.setSecuencia(secuencia);
        }
        fila.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_NODO_INSTANCIA, estadoCodigo));
        fila.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_NODO_INSTANCIA));
        fila.setIntentos(1);
        fila.setSalidaJson(salidaJson);
        return prNodoInstanciaRepository.saveAndFlush(fila);
    }

    @Test
    void fusionaSegunTargetPathEIgnoraNodosQueNoLoDeclaran() throws Exception {
        plantarFila("DATOS_CONTACTO", (short) 1, CatalogCodes.COMPLETADO,
                "{\"correo\":\"a@b.com\",\"indicativo\":\"+57\",\"telefono\":\"3001234567\"}");
        // BIENVENIDA no declara target_path en el seed — su salida debe ignorarse.
        plantarFila("BIENVENIDA", (short) 1, CatalogCodes.COMPLETADO, "{}");

        JsonNode documento = payloadAssembler.ensamblar(instanciaId);

        assertThat(documento.has("contacto")).isTrue();
        assertThat(documento.get("contacto").get("correo").asText()).isEqualTo("a@b.com");
        assertThat(documento.has("BIENVENIDA")).isFalse();
        assertThat(documento.size()).isEqualTo(1);
    }

    @Test
    void usaLaSalidaDeMayorSecuenciaCuandoHayReintentos() throws Exception {
        plantarFila("DATOS_CONTACTO", (short) 1, CatalogCodes.COMPLETADO,
                "{\"correo\":\"viejo@b.com\",\"indicativo\":\"+57\",\"telefono\":\"3000000000\"}");
        plantarFila("DATOS_CONTACTO", (short) 2, CatalogCodes.COMPLETADO,
                "{\"correo\":\"nuevo@b.com\",\"indicativo\":\"+57\",\"telefono\":\"3009999999\"}");

        JsonNode documento = payloadAssembler.ensamblar(instanciaId);

        assertThat(documento.get("contacto").get("correo").asText()).isEqualTo("nuevo@b.com");
    }

    @Test
    void ignoraFilasQueNoEstanCompletadas() throws Exception {
        plantarFila("DATOS_CONTACTO", (short) 1, CatalogCodes.EN_PROCESO,
                "{\"correo\":\"a@b.com\",\"indicativo\":\"+57\",\"telefono\":\"3001234567\"}");

        JsonNode documento = payloadAssembler.ensamblar(instanciaId);

        assertThat(documento.has("contacto")).isFalse();
        assertThat(documento.size()).isEqualTo(0);
    }
}
