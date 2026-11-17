package com.springboot.cloud.cagr.workflow.web.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CambiarActivoFlujoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CrearFlujoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.DuplicarFlujoRequest;

/**
 * Primera prueba HTTP real (MockMvc) de {@code AdminFlowController} -- hasta ahora solo se
 * probaba llamando al servicio directo (ver Javadoc de {@code AdminFlowExceptionHandler}).
 * Opera sobre el flujo ONBOARDING real, pero solo {@code activo} (nunca {@code estado_id} de
 * ninguna version, nunca se publica/despublica nada) -- {@code @Transactional} revierte el
 * cambio al terminar, mismo patron que {@code WorkflowEngineOnboardingFlowTest}/
 * {@code FlowPublicationServiceTest} mutando v1 directo dentro de una transaccion de test.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles({"local", "test"})
@Transactional
class AdminFlowControllerTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private WfNodoRepository wfNodoRepository;

    private Long v1Id() {
        return wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(
                        wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow().getId())
                .orElseThrow()
                .getId();
    }

    @Test
    void listarFlujosIncluyeOnboardingConSusVersionesAnidadas() throws Exception {
        String respuesta = mockMvc.perform(get("/api/admin/flujos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.codigo=='ONBOARDING')].nombre").value(Matchers.contains("Onboarding de usuario")))
                .andReturn().getResponse().getContentAsString();

        JsonNode onboarding = null;
        for (JsonNode flujo : objectMapper.readTree(respuesta)) {
            if ("ONBOARDING".equals(flujo.get("codigo").asText())) {
                onboarding = flujo;
                break;
            }
        }
        assertThat(onboarding).as("la respuesta debe incluir el flujo ONBOARDING").isNotNull();
        assertThat(onboarding.get("versiones")).as("ONBOARDING debe tener al menos una version anidada").isNotEmpty();
        assertThat(onboarding.get("versiones").get(0).get("estado").asText())
                .isIn("BORRADOR", "PUBLICADA", "RETIRADA");
    }

    @Test
    void crearUnProcesoNuevoCreaFlujoVersionBorradorYNodoRaiz() throws Exception {
        CrearFlujoRequest request = new CrearFlujoRequest(
                "test", "FLUJO_PRUEBA_HTTP", "Flujo de prueba HTTP", "creado por AdminFlowControllerTest",
                "ESTADOS_ONBOARDING", "crear via HTTP");

        String respuesta = mockMvc.perform(post("/api/admin/flujos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.flujoCodigo").value("FLUJO_PRUEBA_HTTP"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.estadoVersion").value("BORRADOR"))
                .andExpect(jsonPath("$.nodoRaizCodigo").value("ROOT"))
                .andReturn().getResponse().getContentAsString();

        Long flujoVersionId = objectMapper.readTree(respuesta).get("flujoVersionId").asLong();
        assertThatRaizExisteYEsGrupo(flujoVersionId);
    }

    @Test
    void crearConCodigoYaExistenteEsRechazado() throws Exception {
        CrearFlujoRequest request = new CrearFlujoRequest(
                "test", CODIGO_FLUJO, "No deberia crearse", null, "ESTADOS_ONBOARDING", null);

        mockMvc.perform(post("/api/admin/flujos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("FLUJO_CODIGO_DUPLICADO"));
    }

    @Test
    void duplicarCopiaElArbolCompletoDeOnboardingEnUnFlujoNuevo() throws Exception {
        DuplicarFlujoRequest request = new DuplicarFlujoRequest(
                "test", "FLUJO_DUPLICADO_HTTP", "Duplicado de Onboarding", "via AdminFlowControllerTest", "duplicar via HTTP");

        String respuesta = mockMvc.perform(post("/api/admin/flujos/{codigoOrigen}/duplicar", CODIGO_FLUJO)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.flujoCodigo").value("FLUJO_DUPLICADO_HTTP"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.nodoRaizCodigo").value("ROOT"))
                .andReturn().getResponse().getContentAsString();

        Long flujoVersionId = objectMapper.readTree(respuesta).get("flujoVersionId").asLong();
        assertThatRaizExisteYEsGrupo(flujoVersionId);

        int nodosOrigen = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(v1Id()).size();
        int nodosCopiados = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(flujoVersionId).size();
        assertThat(nodosCopiados).isEqualTo(nodosOrigen);
    }

    @Test
    void instanciasEnCursoDeUnaVersionSinInstanciasDevuelveCero() throws Exception {
        // v1 real acumula instancias sin completar de uso real del sistema (ver CLAUDE.md,
        // "Datos obsoletos en BD de ms-onboarding") -- una version recien creada, sin ninguna
        // instancia posible todavia, es el unico caso determinista de "cero" disponible.
        CrearFlujoRequest request = new CrearFlujoRequest(
                "test", "FLUJO_PRUEBA_CONTEO", "Flujo de prueba conteo", null, "ESTADOS_ONBOARDING", null);
        String respuestaCrear = mockMvc.perform(post("/api/admin/flujos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Long flujoVersionId = objectMapper.readTree(respuestaCrear).get("flujoVersionId").asLong();

        mockMvc.perform(get("/api/admin/flujos/versiones/{id}/instancias-en-curso", flujoVersionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enCurso").value(0));
    }

    private void assertThatRaizExisteYEsGrupo(Long flujoVersionId) {
        assertThat(wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(flujoVersionId))
                .filteredOn(n -> n.getNodoPadre() == null)
                .as("debe existir exactamente un nodo raiz")
                .hasSize(1)
                .allSatisfy(n -> assertThat(n.getCodigo()).isEqualTo("ROOT"));
    }

    @Test
    void desactivarYActivarSonIdempotentesYDevuelvenElFlujoActualizado() throws Exception {
        CambiarActivoFlujoRequest request = new CambiarActivoFlujoRequest("test", "desactivar para el test HTTP");

        mockMvc.perform(post("/api/admin/flujos/{codigo}/desactivar", CODIGO_FLUJO)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigo").value(CODIGO_FLUJO))
                .andExpect(jsonPath("$.activo").value(false));

        // Idempotente: desactivar un flujo ya inactivo no es un error.
        mockMvc.perform(post("/api/admin/flujos/{codigo}/desactivar", CODIGO_FLUJO)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(false));

        mockMvc.perform(post("/api/admin/flujos/{codigo}/activar", CODIGO_FLUJO)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CambiarActivoFlujoRequest("test", "reactivar"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(true));
    }

    @Test
    void desactivarUnFlujoInexistenteDevuelve404() throws Exception {
        CambiarActivoFlujoRequest request = new CambiarActivoFlujoRequest("test", null);

        mockMvc.perform(post("/api/admin/flujos/{codigo}/desactivar", "NO_EXISTE_ESTE_CODIGO")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("FLOW_NOT_FOUND"));
    }
}
