package com.springboot.cloud.cagr.workflow.web.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.PrConsolidacion;
import com.springboot.cloud.cagr.workflow.engine.WorkflowEngine;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.repository.PrConsolidacionRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.testsupport.FlujoOnboardingPublicadoExtension;

/**
 * Recorrido HTTP real (MockMvc) de {@code AdminConsolidationController} —
 * primera vez que este controller se prueba via HTTP en vez de invocando el
 * servicio directo, precisamente para verificar el {@code @Order} de
 * {@code AdminFlowExceptionHandler} (ver su Javadoc) con las dos excepciones
 * nuevas de este prompt. NO usa {@code @Transactional}: crea la instancia via
 * {@code workflowEngine.crearInstancia} — limpieza explicita en {@code @AfterEach}.
 *
 * <p>{@link FlujoOnboardingPublicadoExtension} deja v1 PUBLICADA antes de cada test y la
 * restaura después, siempre — ver su Javadoc.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles({"local", "test"})
@ExtendWith(FlujoOnboardingPublicadoExtension.class)
class AdminConsolidationControllerTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private CatalogService catalogService;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @Autowired
    private PrConsolidacionRepository prConsolidacionRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private String instanciaId;

    @BeforeEach
    void prepararInstanciaPublicada() {
        // v1 ya esta PUBLICADA (FlujoOnboardingPublicadoExtension corrio antes).
        InstanciaVista instanciaVista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        instanciaId = instanciaVista.instanciaId();
    }

    @AfterEach
    void limpiar() {
        if (instanciaId != null) {
            prInstanciaRepository.findById(instanciaId).ifPresent(prInstanciaRepository::delete);
        }
    }

    private PrConsolidacion plantarConsolidacion(String estadoCodigo) {
        PrConsolidacion fila = new PrConsolidacion();
        fila.setInstancia(prInstanciaRepository.getReferenceById(instanciaId));
        fila.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_CONSOLIDACION, estadoCodigo));
        fila.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_CONSOLIDACION));
        fila.setIntentos(1);
        fila.setErrorDetalle(CatalogCodes.FALLIDA.equals(estadoCodigo) ? "error de prueba" : null);
        return prConsolidacionRepository.saveAndFlush(fila);
    }

    @Test
    void listarPorEstadoDevuelveLasConsolidacionesEnEseEstado() throws Exception {
        plantarConsolidacion(CatalogCodes.FALLIDA);

        // GET /api/admin/consolidaciones?estado=FALLIDA lista TODAS las filas FALLIDA de la base
        // -- no solo la que planto este test. En una base de desarrollo compartida puede haber
        // otras (otro test de esta misma clase, una prueba manual anterior), asi que no se puede
        // asumir que la fila de este test sea $[0] -- se busca la fila propia por instanciaId
        // dentro de la lista completa, sea cual sea su posicion.
        String body = mockMvc.perform(get("/api/admin/consolidaciones").param("estado", "FALLIDA"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode filaPropia = buscarPorInstanciaId(body, instanciaId);
        assertThat(filaPropia).as("la fila de instanciaId=%s debe estar en la lista de FALLIDA", instanciaId).isNotNull();
        assertThat(filaPropia.path("estadoCodigo").asText()).isEqualTo("FALLIDA");
        assertThat(filaPropia.path("errorDetalle").asText()).isEqualTo("error de prueba");
    }

    private JsonNode buscarPorInstanciaId(String jsonArray, String instanciaIdBuscado) throws Exception {
        for (JsonNode fila : objectMapper.readTree(jsonArray)) {
            if (instanciaIdBuscado.equals(fila.path("instanciaId").asText())) {
                return fila;
            }
        }
        return null;
    }

    @Test
    void listarConEstadoInvalidoDevuelve400() throws Exception {
        mockMvc.perform(get("/api/admin/consolidaciones").param("estado", "NO_EXISTE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("CODIGO_CATALOGO_INVALIDO"));
    }

    @Test
    void reintentarSobreFallidaReejecutaYDevuelveElResumenActualizado() throws Exception {
        plantarConsolidacion(CatalogCodes.FALLIDA);

        mockMvc.perform(post("/api/admin/consolidaciones/" + instanciaId + "/reintentar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.instanciaId").value(instanciaId))
                // Sin pasos completados plantados, el payload no tiene ni "contacto" ni "seguridad" ->
                // vuelve a fallar la validacion — lo que importa aqui es que el reintento SE EJECUTO
                // (intentos avanzo), no que haya tenido exito.
                .andExpect(jsonPath("$.intentos").value(2));
    }

    @Test
    void reintentarSobreCompletadaDevuelve409() throws Exception {
        plantarConsolidacion(CatalogCodes.COMPLETADA);

        mockMvc.perform(post("/api/admin/consolidaciones/" + instanciaId + "/reintentar"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("ESTADO_INVALIDO"));
    }

    @Test
    void reintentarSobreInstanciaSinConsolidacionDevuelve404() throws Exception {
        mockMvc.perform(post("/api/admin/consolidaciones/no-existe-esta-instancia/reintentar"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("CONSOLIDATION_NOT_FOUND"));
    }
}
