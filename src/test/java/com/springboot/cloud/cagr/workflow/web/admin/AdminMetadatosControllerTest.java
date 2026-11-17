package com.springboot.cloud.cagr.workflow.web.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;

/**
 * Contra el catalogo real sembrado por {@code sql/13_seed_catalogo_metadatos_wf.sql} — no hay
 * dato propio del test que sembrar (el catalogo lo administra desarrollo, no un CRUD), asi que se
 * verifica por valores especificos y conocidos (un {@code renderKey}/{@code handlerKey} puntual),
 * nunca por conteo total de filas — mismo criterio de aislamiento que el resto del proyecto: no
 * asumir "todo lo que hay", solo lo propio/conocido.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles({"local", "test"})
class AdminMetadatosControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void listaTiposPasoConOtpInputDisponibleYSusCampos() throws Exception {
        mockMvc.perform(get("/api/admin/metadatos/tipos-paso"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.renderKey=='otp_input')].estado").value(org.hamcrest.Matchers.contains("DISPONIBLE")))
                .andExpect(jsonPath("$[?(@.renderKey=='otp_input')].campos.length()").value(org.hamcrest.Matchers.contains(4)))
                .andExpect(jsonPath("$[?(@.renderKey=='document_capture')].estado").value(org.hamcrest.Matchers.contains("EN_DESARROLLO")))
                .andExpect(jsonPath("$[?(@.renderKey=='document_capture')].campos.length()").value(org.hamcrest.Matchers.contains(0)));
    }

    @Test
    void filtroSoloDisponiblesExcluyeLosEnDesarrollo() throws Exception {
        mockMvc.perform(get("/api/admin/metadatos/tipos-paso").param("soloDisponibles", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.renderKey=='document_capture')]").isEmpty())
                .andExpect(jsonPath("$[?(@.renderKey=='otp_input')]").isNotEmpty());
    }

    @Test
    void obtenerTipoPasoPorRenderKeyDevuelveElDetalleCompleto() throws Exception {
        mockMvc.perform(get("/api/admin/metadatos/tipos-paso/email_link_wait"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombreHumano").value("Validacion de correo por enlace"))
                .andExpect(jsonPath("$.asincrono").value(true))
                .andExpect(jsonPath("$.campos.length()").value(3))
                .andExpect(jsonPath("$.schemaConfigurable").value(false))
                .andExpect(jsonPath("$.schemaSalida.type").value("object"))
                .andExpect(jsonPath("$.schemaSalida.additionalProperties").value(false));
    }

    @Test
    void obtenerTipoPasoDynamicFormTieneSchemaConfigurableYSinSchemaFijo() throws Exception {
        mockMvc.perform(get("/api/admin/metadatos/tipos-paso/dynamic_form"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("EN_DESARROLLO"))
                .andExpect(jsonPath("$.schemaConfigurable").value(true))
                .andExpect(jsonPath("$.schemaSalida").doesNotExist());
    }

    @Test
    void obtenerTipoPasoInexistenteDevuelve404() throws Exception {
        mockMvc.perform(get("/api/admin/metadatos/tipos-paso/RENDER_KEY_QUE_NO_EXISTE"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("TIPO_METADATO_NOT_FOUND"));
    }

    @Test
    void listaTiposAccionConWsNotifyYSusTresMomentos() throws Exception {
        mockMvc.perform(get("/api/admin/metadatos/tipos-accion"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.handlerKey=='WS_NOTIFY')].momentosPermitidos.length()")
                        .value(org.hamcrest.Matchers.contains(3)));
    }

    @Test
    void obtenerTipoAccionPorHandlerKeyDevuelveElDetalle() throws Exception {
        mockMvc.perform(get("/api/admin/metadatos/tipos-accion/OTP_VERIFY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("DISPONIBLE"))
                .andExpect(jsonPath("$.momentosPermitidos[0]").value("AL_ENVIAR"));
    }

    @Test
    void obtenerTipoAccionInexistenteDevuelve404() throws Exception {
        mockMvc.perform(get("/api/admin/metadatos/tipos-accion/HANDLER_KEY_QUE_NO_EXISTE"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("TIPO_METADATO_NOT_FOUND"));
    }
}
