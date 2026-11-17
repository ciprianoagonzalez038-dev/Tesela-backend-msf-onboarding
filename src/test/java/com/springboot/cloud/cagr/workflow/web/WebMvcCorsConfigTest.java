package com.springboot.cloud.cagr.workflow.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;

/**
 * Prueba de REGRESIÓN de DOS incidentes reales, ambos en {@code WebMvcCorsConfig} — ninguno lo
 * detectó ningún test anterior porque NINGUNO ejercitaba la cadena de filtros de servlet con un
 * header {@code Origin} real:
 *
 * <ol>
 * <li>Un {@code @Bean CorsConfigurationSource} suelto no conecta con Spring MVC — el CORS de la
 * API HTTP quedó completamente inerte desde la migración a {@code ConfigService} hasta que un
 * cliente real lo reportó. Arreglado con un {@code CorsFilter} explícito.</li>
 * <li>Escribiendo ESTE MISMO test se encontró un SEGUNDO bug: {@code corsConfigurationSource()}
 * matcheaba contra {@code request.getServletPath()}, que funciona en Tomcat real pero no en
 * {@code MockMvc} (comportamiento distinto de simulación de mapeo de servlet) — el patrón nunca
 * matcheaba en el test, {@code CorsFilter} recibía una config {@code null} y rechazaba TODO
 * preflight, incluso de un origen permitido. Arreglado usando {@code request.getRequestURI()}.</li>
 * </ol>
 *
 * <p><b>Por qué {@code @SpringBootTest} + {@code @AutoConfigureMockMvc} (no
 * {@code @WebMvcTest})</b>: {@code @AutoConfigureMockMvc} registra en {@code MockMvc} TODOS los
 * beans {@code Filter}/{@code FilterRegistrationBean} del contexto — incluido el
 * {@code CorsFilter} de {@code WebMvcCorsConfig} — exactamente la cadena real de servlet. Un
 * {@code @WebMvcTest} no arranca el contexto completo (no tendría {@code ConfigService} real
 * disponible) y, más importante, ambos bugs son sobre CÓMO se registra/matchea un filtro en el
 * contenedor servlet — un test que no pase por esa cadena real no los habría detectado, que es
 * justo lo que pasó. Confirmado manualmente contra el código anterior a cada arreglo: este test
 * FALLA (ningún header {@code Access-Control-Allow-Origin}, preflight permitido rechazado con
 * 403 "Invalid CORS request") en ambos casos.</p>
 *
 * <p>Orígenes de prueba desde {@code StaticTestConfigServiceImpl} (perfil {@code test}):
 * {@code http://localhost:5000,http://localhost:5001} — el mismo valor real que quedó vigente
 * en ms-parametrizacion tras la corrección de este incidente (ver CLAUDE.md).</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles({"local", "test"})
class WebMvcCorsConfigTest {

    private static final String RUTA_PROTEGIDA = "/api/v1/onboarding/instancias";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void preflightConOrigenPermitidoDevuelveAccessControlAllowOrigin() throws Exception {
        mockMvc.perform(options(RUTA_PROTEGIDA)
                        .header("Origin", "http://localhost:5000")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5000"));
    }

    @Test
    void preflightConOtroOrigenPermitidoTambienPasa() throws Exception {
        mockMvc.perform(options(RUTA_PROTEGIDA)
                        .header("Origin", "http://localhost:5001")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5001"));
    }

    @Test
    void preflightConOrigenNoPermitidoLoRechaza() throws Exception {
        mockMvc.perform(options(RUTA_PROTEGIDA)
                        .header("Origin", "http://evil.com")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Content-Type"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void peticionNormalConOrigenPermitidoIncluyeElHeaderAccessControlAllowOrigin() throws Exception {
        // Instancia inexistente a proposito: el 404 de negocio es irrelevante para esta prueba
        // — lo que importa es que el header CORS se agrego ANTES de que el request llegara al
        // controller, sin importar el desenlace de negocio.
        mockMvc.perform(get(RUTA_PROTEGIDA + "/no-existe-para-prueba-de-cors")
                        .header("Origin", "http://localhost:5000"))
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5000"));
    }

    @Test
    void peticionNormalConOrigenNoPermitidoNoIncluyeElHeader() throws Exception {
        mockMvc.perform(get(RUTA_PROTEGIDA + "/no-existe-para-prueba-de-cors")
                        .header("Origin", "http://evil.com"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
