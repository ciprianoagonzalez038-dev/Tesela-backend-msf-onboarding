package com.springboot.cloud.cagr.workflow.web.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.domain.WfTipoPaso;
import com.springboot.cloud.cagr.workflow.engine.FlowDefinitionService;
import com.springboot.cloud.cagr.workflow.engine.FlowPublicationService;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoAccionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfTipoPasoRepository;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ActualizarNodoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CambiarActivoRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CrearAccionRequest;
import com.springboot.cloud.cagr.workflow.web.admin.dto.CrearNodoRequest;

/**
 * Recorrido HTTP real (MockMvc) de {@code AdminNodoController} — el clonado automatico, la
 * invalidacion de cache y la copia de schema/asincrono solo se verifican de punta a punta a
 * traves de {@link com.springboot.cloud.cagr.workflow.engine.NodoAdminService} (no llamando al
 * servicio directo), asi que necesitan la vuelta HTTP completa. {@code @Transactional} — mismo
 * patron que {@code FlowPublicationServiceTest} (publica un CLON, nunca v1 real; todo se
 * revierte al terminar el test).
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles({"local", "test"})
@Transactional
class AdminNodoControllerTest {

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

    @Autowired
    private WfNodoAccionRepository wfNodoAccionRepository;

    @Autowired
    private WfTipoPasoRepository wfTipoPasoRepository;

    @Autowired
    private CatalogService catalogService;

    @Autowired
    private FlowPublicationService flowPublicationService;

    @Autowired
    private FlowDefinitionService flowDefinitionService;

    private Long borradorId;
    private Long publicadaId;

    @BeforeEach
    void prepararClones() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo("ONBOARDING").orElseThrow();
        Long v1Id = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow().getId();

        borradorId = flowPublicationService.clonarVersion(v1Id, "test", "borrador de prueba AdminNodoControllerTest").getId();

        WfFlujoVersion clonAPublicar = flowPublicationService.clonarVersion(v1Id, "test", "publicada de prueba AdminNodoControllerTest");
        flowPublicationService.publicar(clonAPublicar.getId(), "test");
        publicadaId = clonAPublicar.getId();
    }

    @Test
    void editarSoloElNombreEsCosmeticoSeAplicaDirectoYLaCacheReflejaElCambio() throws Exception {
        WfNodo actual = wfNodoRepository.findByFlujoVersionIdAndCodigo(publicadaId, "BIENVENIDA").orElseThrow();
        // Primero la cachea con el valor VIEJO -- si NodoAdminService no invalidara, la lectura
        // posterior seguiria devolviendo "Bienvenida" en vez del nombre nuevo.
        assertThat(flowDefinitionService.cargarArbol(publicadaId).porCodigo().get("BIENVENIDA").getNombre())
                .isEqualTo(actual.getNombre());

        // estadoEntradaId/estadoResultanteId van null: un nodo PASO ya no los recibe del request
        // (se resuelven desde renderKey, ver aplicarTipoPaso) -- enviarlos no nulos se rechaza
        // (ver estadoEnRequestParaUnPasoEsRechazado, mas abajo).
        ActualizarNodoRequest request = new ActualizarNodoRequest(
                "test", "Bienvenida (editado)", actual.getObligatorio(), actual.getAsincrono(), actual.getRenderKey(),
                null, null, actual.getTimeoutSegundos(),
                objectMapper.readTree(actual.getConfigJson()),
                actual.getSchemaEntrada() == null ? null : objectMapper.readTree(actual.getSchemaEntrada()),
                "solo cambia el nombre");

        mockMvc.perform(put("/api/admin/flujos/versiones/{id}/nodos/BIENVENIDA", publicadaId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flujoVersionId").value(publicadaId))
                .andExpect(jsonPath("$.borradorCreado").value(false))
                .andExpect(jsonPath("$.nodo.nombre").value("Bienvenida (editado)"));

        assertThat(flowDefinitionService.cargarArbol(publicadaId).porCodigo().get("BIENVENIDA").getNombre())
                .isEqualTo("Bienvenida (editado)");
    }

    @Test
    void editarUnCampoEstructuralSobreUnaPublicadaClonaYDejaLaOriginalIntacta() throws Exception {
        WfNodo actual = wfNodoRepository.findByFlujoVersionIdAndCodigo(publicadaId, "BIENVENIDA").orElseThrow();
        boolean obligatorioOriginal = actual.getObligatorio();

        ActualizarNodoRequest request = new ActualizarNodoRequest(
                "test", actual.getNombre(), !obligatorioOriginal, actual.getAsincrono(), actual.getRenderKey(),
                null, null, actual.getTimeoutSegundos(),
                objectMapper.readTree(actual.getConfigJson()),
                actual.getSchemaEntrada() == null ? null : objectMapper.readTree(actual.getSchemaEntrada()),
                "cambia obligatorio, es estructural");

        String respuesta = mockMvc.perform(put("/api/admin/flujos/versiones/{id}/nodos/BIENVENIDA", publicadaId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.borradorCreado").value(true))
                .andExpect(jsonPath("$.nodo.obligatorio").value(!obligatorioOriginal))
                .andReturn().getResponse().getContentAsString();

        Long nuevoId = objectMapper.readTree(respuesta).get("flujoVersionId").asLong();
        assertThat(nuevoId).isNotEqualTo(publicadaId);

        WfNodo original = wfNodoRepository.findByFlujoVersionIdAndCodigo(publicadaId, "BIENVENIDA").orElseThrow();
        assertThat(original.getObligatorio()).isEqualTo(obligatorioOriginal);
    }

    @Test
    void crearUnPasoCopiaAsincronoSchemaSalidaYEstadosDesdeElCatalogo() throws Exception {
        WfTipoPaso tipoWelcome = wfTipoPasoRepository.findByRenderKey("welcome").orElseThrow();
        WfFlujo flujo = wfFlujoRepository.findByCodigo("ONBOARDING").orElseThrow();
        String raizCodigo = catalogService.codigoPorId(flujo.getCatalogoEstadosRootId());
        Long estadoResultanteEsperado = catalogService.idPorCodigo(raizCodigo, tipoWelcome.getEstadoResultanteCodigo());

        CrearNodoRequest request = new CrearNodoRequest(
                "test", "CIERRE", "DESPEDIDA_EXTRA", CatalogCodes.PASO, "Despedida extra",
                true, null, "welcome", null, null, null, null,
                objectMapper.readTree("{\"ui\":{\"tituloKey\":\"onboarding.despedida.titulo\"}}"), null, "crea paso nuevo");

        mockMvc.perform(post("/api/admin/flujos/versiones/{id}/nodos", borradorId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.borradorCreado").value(false))
                .andExpect(jsonPath("$.nodo.codigo").value("DESPEDIDA_EXTRA"))
                .andExpect(jsonPath("$.nodo.asincrono").value(tipoWelcome.getAsincrono()))
                .andExpect(jsonPath("$.nodo.schemaSalida.type").value("object"))
                .andExpect(jsonPath("$.nodo.estadoEntradaId").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.nodo.estadoResultanteId").value(estadoResultanteEsperado));
    }

    /**
     * estadoEntradaId/estadoResultanteId ya no se configuran por request para un PASO -- los
     * define el tipo (ver "Datos movidos al catálogo de tipos" en CLAUDE.md). Enviarlos no nulos
     * se rechaza explícitamente, en vez de ignorarse en silencio.
     */
    @Test
    void estadoEnRequestParaUnPasoEsRechazado() throws Exception {
        CrearNodoRequest request = new CrearNodoRequest(
                "test", "CIERRE", "DESPEDIDA_CON_ESTADO", CatalogCodes.PASO, "Despedida con estado",
                true, null, "welcome", 15L, null, null, null,
                objectMapper.readTree("{\"ui\":{\"tituloKey\":\"onboarding.despedida.titulo\"}}"), null,
                "intenta mandar estadoEntradaId, debe rechazarse");

        mockMvc.perform(post("/api/admin/flujos/versiones/{id}/nodos", borradorId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("ESTADO_NO_CONFIGURABLE_POR_NODO"));

        assertThat(wfNodoRepository.findByFlujoVersionIdAndCodigo(borradorId, "DESPEDIDA_CON_ESTADO")).isEmpty();
    }

    @Test
    void crearUnPasoConConfigJsonSinElCampoObligatorioEsRechazado() throws Exception {
        CrearNodoRequest request = new CrearNodoRequest(
                "test", "CIERRE", "DESPEDIDA_INVALIDA", CatalogCodes.PASO, "Despedida invalida",
                true, null, "welcome", null, null, null, null,
                objectMapper.readTree("{}"), null, "config_json sin ui.tituloKey");

        mockMvc.perform(post("/api/admin/flujos/versiones/{id}/nodos", borradorId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("CONFIG_JSON_INVALIDO"));
    }

    @Test
    void elArbolDeAdministracionIncluyeNodosInactivosMarcados() throws Exception {
        mockMvc.perform(post("/api/admin/flujos/versiones/{id}/nodos/CODIGO_OTP/desactivar", borradorId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CambiarActivoRequest("test", "desactivar para el test de arbol"))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/flujos/versiones/{id}/nodos/arbol", borradorId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$..[?(@.codigo=='CODIGO_OTP')].activo").value(org.hamcrest.Matchers.contains(false)))
                .andExpect(jsonPath("$..[?(@.codigo=='DATOS_CONTACTO')].activo").value(org.hamcrest.Matchers.contains(true)));
    }

    // ── CRUD de acciones (Capa 1 de Prioridad 2) ──────────────────────────

    @Test
    void listarAccionesDeCodigoOtpDevuelveOtpSendYOtpVerifyDelSeed() throws Exception {
        mockMvc.perform(get("/api/admin/flujos/versiones/{id}/nodos/CODIGO_OTP/acciones", borradorId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.handlerKey=='OTP_SEND')].momento").value(org.hamcrest.Matchers.contains("AL_ENTRAR")))
                .andExpect(jsonPath("$[?(@.handlerKey=='OTP_VERIFY')].momento").value(org.hamcrest.Matchers.contains("AL_ENVIAR")))
                .andExpect(jsonPath("$[?(@.handlerKey=='OTP_SEND')].activo").value(org.hamcrest.Matchers.contains(true)));
    }

    @Test
    void crearAccionConMomentoNoPermitidoEsRechazada() throws Exception {
        // OTP_SEND solo permite AL_ENTRAR en el catalogo (wf_tipo_accion.momentos_permitidos).
        CrearAccionRequest request = new CrearAccionRequest(
                "test", "AL_ENVIAR", "OTP_SEND", null, true, null, "momento no permitido para OTP_SEND");

        mockMvc.perform(post("/api/admin/flujos/versiones/{id}/nodos/CODIGO_OTP/acciones", borradorId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("MOMENTO_NO_PERMITIDO"));
    }

    @Test
    void crearAccionConHandlerKeyInexistenteEsRechazada() throws Exception {
        CrearAccionRequest request = new CrearAccionRequest(
                "test", "AL_ENTRAR", "HANDLER_QUE_NO_EXISTE", null, true, null, "handler_key inexistente");

        mockMvc.perform(post("/api/admin/flujos/versiones/{id}/nodos/CODIGO_OTP/acciones", borradorId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("HANDLER_KEY_NO_DISPONIBLE"));
    }

    @Test
    void crearAccionEnUnNodoGrupoEsRechazada() throws Exception {
        // CONTACTO es GRUPO -- nunca es el nodo actual de una instancia, la accion nunca se despacharia.
        CrearAccionRequest request = new CrearAccionRequest(
                "test", "AL_COMPLETAR", "WS_NOTIFY", null, false, null, "no deberia poder crearse en un GRUPO");

        mockMvc.perform(post("/api/admin/flujos/versiones/{id}/nodos/CONTACTO/acciones", borradorId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("NODO_NO_ES_PASO"));
    }

    @Test
    void crearAccionSobreUnaPublicadaClonaYLaOriginalQuedaIntacta() throws Exception {
        CrearAccionRequest request = new CrearAccionRequest(
                "test", "AL_COMPLETAR", "WS_NOTIFY", null, false, null, "estructural sobre una PUBLICADA");

        String respuesta = mockMvc.perform(post("/api/admin/flujos/versiones/{id}/nodos/BIENVENIDA/acciones", publicadaId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.borradorCreado").value(true))
                .andExpect(jsonPath("$.accion.handlerKey").value("WS_NOTIFY"))
                .andReturn().getResponse().getContentAsString();

        Long nuevoId = objectMapper.readTree(respuesta).get("flujoVersionId").asLong();
        assertThat(nuevoId).isNotEqualTo(publicadaId);

        WfNodo bienvenidaOriginal = wfNodoRepository.findByFlujoVersionIdAndCodigo(publicadaId, "BIENVENIDA").orElseThrow();
        assertThat(wfNodoAccionRepository.findByNodoIdOrderByOrdenAsc(bienvenidaOriginal.getId()))
                .as("la version PUBLICADA original no debio modificarse")
                .extracting(a -> a.getHandlerKey())
                .containsExactly("PROCESS_CONSOLIDATE");
    }

    @Test
    void desactivarYActivarUnaAccionExistenteSonEstructuralesEIdempotentes() throws Exception {
        WfNodo codigoOtp = wfNodoRepository.findByFlujoVersionIdAndCodigo(borradorId, "CODIGO_OTP").orElseThrow();
        Long accionId = wfNodoAccionRepository.findByNodoIdOrderByOrdenAsc(codigoOtp.getId()).stream()
                .filter(a -> "OTP_SEND".equals(a.getHandlerKey()))
                .findFirst().orElseThrow().getId();

        CambiarActivoRequest request = new CambiarActivoRequest("test", "desactivar OTP_SEND para el test");

        mockMvc.perform(post("/api/admin/flujos/versiones/{id}/nodos/CODIGO_OTP/acciones/{accionId}/desactivar", borradorId, accionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.borradorCreado").value(false))
                .andExpect(jsonPath("$.accion.activo").value(false));

        // Idempotente: desactivar de nuevo no es un error.
        mockMvc.perform(post("/api/admin/flujos/versiones/{id}/nodos/CODIGO_OTP/acciones/{accionId}/desactivar", borradorId, accionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accion.activo").value(false));

        mockMvc.perform(post("/api/admin/flujos/versiones/{id}/nodos/CODIGO_OTP/acciones/{accionId}/activar", borradorId, accionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CambiarActivoRequest("test", "reactivar OTP_SEND"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accion.activo").value(true));
    }
}
