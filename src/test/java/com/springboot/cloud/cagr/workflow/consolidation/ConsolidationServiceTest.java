package com.springboot.cloud.cagr.workflow.consolidation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.PrConsolidacion;
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.repository.PrConsolidacionRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.testsupport.FlujoOnboardingPublicadoExtension;

/**
 * NO usa {@code @Transactional} — {@code ConsolidationService.consolidar} es
 * {@code REQUIRES_NEW}: si el test fuera transaccional, la fila de
 * {@code pr_instancia} creada por {@code workflowEngine.crearInstancia}
 * seguiria sin comitear en la conexion del test cuando
 * {@code prInstanciaRepository.getReferenceById} intente referenciarla por
 * FK desde la transaccion REQUIRES_NEW (conexion distinta). Mismo patron que
 * {@code IdempotencyServiceTest}/{@code OnboardingControllerTest}: limpieza
 * explicita en {@code @AfterEach}.
 *
 * <p>{@link FlujoOnboardingPublicadoExtension} deja v1 PUBLICADA antes de cada test y la
 * restaura despues, SIEMPRE (garantia de JUnit 5 sobre {@code AfterEachCallback}) -- ver Javadoc
 * de la extension para por que esto ya no es un {@code @BeforeEach}/{@code @AfterEach} propio de
 * esta clase.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@ExtendWith(FlujoOnboardingPublicadoExtension.class)
class ConsolidationServiceTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Autowired
    private ConsolidationService consolidationService;

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private WfNodoRepository wfNodoRepository;

    @Autowired
    private PrNodoInstanciaRepository prNodoInstanciaRepository;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @Autowired
    private PrConsolidacionRepository prConsolidacionRepository;

    @Autowired
    private CatalogService catalogService;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String instanciaId;
    private WfFlujoVersion version;

    @BeforeEach
    void prepararInstancia() {
        // v1 ya esta PUBLICADA (FlujoOnboardingPublicadoExtension corrio antes) -- solo falta
        // crear la instancia real que cada test necesita.
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        version = wfFlujoVersionRepository.findByFlujoIdAndVersion(flujo.getId(), 1).orElseThrow();

        InstanciaVista instanciaVista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        instanciaId = instanciaVista.instanciaId();
    }

    @AfterEach
    void limpiar() {
        // Solo limpia la pr_instancia propia -- la restauracion de la version de ONBOARDING ya
        // no vive aca, la maneja FlujoOnboardingPublicadoExtension en un callback SEPARADO, que
        // corre sin importar si esta limpieza revienta.
        if (instanciaId != null) {
            prInstanciaRepository.findById(instanciaId).ifPresent(prInstanciaRepository::delete);
        }
    }

    private void plantarFila(String codigoNodo, String salidaJson) {
        WfNodo nodo = wfNodoRepository.findByFlujoVersionIdAndCodigo(version.getId(), codigoNodo).orElseThrow();
        // crearInstancia() ya planta una fila PENDIENTE (secuencia=1) para el nodo de entrada
        // (DATOS_CONTACTO) — reusarla en vez de intentar insertar un duplicado que choca contra
        // uq_pr_nodo_instancia (instancia_id, nodo_id, secuencia).
        PrNodoInstancia fila = prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId).stream()
                .filter(f -> f.getNodo().getId().equals(nodo.getId()) && f.getSecuencia() == (short) 1)
                .findFirst()
                .orElseGet(PrNodoInstancia::new);
        if (fila.getId() == null) {
            fila.setInstancia(prInstanciaRepository.getReferenceById(instanciaId));
            fila.setNodo(nodo);
            fila.setSecuencia((short) 1);
        }
        fila.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_NODO_INSTANCIA, CatalogCodes.COMPLETADO));
        fila.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_NODO_INSTANCIA));
        fila.setIntentos(1);
        fila.setSalidaJson(salidaJson);
        prNodoInstanciaRepository.saveAndFlush(fila);
    }

    private void plantarPayloadValidoCompleto() {
        plantarFila("DATOS_CONTACTO", "{\"correo\":\"a@b.com\",\"indicativo\":\"+57\",\"telefono\":\"3001234567\"}");
        plantarFila("CONSENTIMIENTO_BIOMETRICO", "{\"otorgado\":true}");
    }

    @Test
    void primeraInvocacionConsolidaConPayloadValido() {
        plantarPayloadValidoCompleto();

        ConsolidationResult resultado = consolidationService.consolidar(instanciaId);

        assertThat(resultado.exitosa()).isTrue();
        PrConsolidacion fila = prConsolidacionRepository.findByInstanciaId(instanciaId).orElseThrow();
        assertThat(catalogService.codigoPorId(fila.getEstadoId())).isEqualTo(CatalogCodes.COMPLETADA);
        assertThat(fila.getIntentos()).isEqualTo(1);
        assertThat(fila.getPayloadConsolidado()).contains("a@b.com");
    }

    @Test
    void segundaInvocacionConEstadoCompletadaNoReejecuta() {
        plantarPayloadValidoCompleto();
        consolidationService.consolidar(instanciaId);
        PrConsolidacion primeraFila = prConsolidacionRepository.findByInstanciaId(instanciaId).orElseThrow();
        int intentosTrasPrimera = primeraFila.getIntentos();

        ConsolidationResult segundoResultado = consolidationService.consolidar(instanciaId);

        assertThat(segundoResultado.exitosa()).isTrue();
        PrConsolidacion filaTrasSegunda = prConsolidacionRepository.findByInstanciaId(instanciaId).orElseThrow();
        assertThat(filaTrasSegunda.getIntentos()).isEqualTo(intentosTrasPrimera);
    }

    @Test
    void payloadInvalidoDejaLaFilaEnFallidaConIntentosIncrementado() {
        // Falta CONSENTIMIENTO_BIOMETRICO: OnboardingPayload.seguridad queda null -> @NotNull falla.
        plantarFila("DATOS_CONTACTO", "{\"correo\":\"a@b.com\",\"indicativo\":\"+57\",\"telefono\":\"3001234567\"}");

        ConsolidationResult resultado = consolidationService.consolidar(instanciaId);

        assertThat(resultado.exitosa()).isFalse();
        assertThat(resultado.errorDetalle()).isNotBlank();

        PrConsolidacion fila = prConsolidacionRepository.findByInstanciaId(instanciaId).orElseThrow();
        assertThat(catalogService.codigoPorId(fila.getEstadoId())).isEqualTo(CatalogCodes.FALLIDA);
        assertThat(fila.getIntentos()).isEqualTo(1);
        assertThat(fila.getErrorDetalle()).isNotBlank();

        // Un reintento posterior incrementa intentos de nuevo.
        ConsolidationResult segundoResultado = consolidationService.consolidar(instanciaId);
        assertThat(segundoResultado.exitosa()).isFalse();
        PrConsolidacion filaTrasSegunda = prConsolidacionRepository.findByInstanciaId(instanciaId).orElseThrow();
        assertThat(filaTrasSegunda.getIntentos()).isEqualTo(2);
    }
}
