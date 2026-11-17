package com.springboot.cloud.cagr.workflow.web;

import java.util.Arrays;
import java.util.List;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import com.springboot.cloud.cagr.workflow.messaging.MessagingProperties;

/**
 * CORS de la API HTTP de ejecución ({@code OnboardingController}) y del callback público
 * ({@code PublicCallbackController}) — orígenes desde
 * {@link MessagingProperties#getAllowedOrigins()} (reutilizada: mismo listado de confianza
 * que gobierna el endpoint STOMP, ver {@code WebSocketConfig}). Nunca un wildcard
 * hardcodeado.
 *
 * <p><b>{@code CorsConfigurationSource} en vez de {@code WebMvcConfigurer.addCorsMappings}
 * — deliberado.</b> {@code addCorsMappings} se evalúa una única vez al inicializar el
 * {@code HandlerMapping}, el mismo problema estructural que tienen los crons de
 * {@code SchedulerProperties} (ver {@code ConfigServiceCronTrigger}): un cambio de
 * {@code MENSAJERIA_ORIGENES_PERMITIDOS} en ms-parametrizacion nunca se habría
 * reflejado sin reiniciar. A diferencia de los crons, acá no hace falta ningún
 * {@code Trigger} custom: Spring invoca {@code getCorsConfiguration(request)} EN CADA
 * petición, así que construir la configuración fresca ahí adentro (leyendo
 * {@link MessagingProperties#getAllowedOrigins()}, ya "live" desde la migración a
 * {@code ConfigService}) alcanza para que el CORS quede genuinamente dinámico.</p>
 *
 * <p><b>INCIDENTE REAL — un {@code @Bean CorsConfigurationSource} suelto NO conecta con
 * Spring MVC.</b> La primera versión de este arreglo se quedó ahí: declaró el bean de arriba
 * y asumió que alcanzaba. No alcanza — ningún test lo detectó (ningún test de este proyecto
 * ejercita la cadena de filtros de servlet con un header {@code Origin} real) y quedó
 * desplegado así, con el CORS de la API HTTP completamente INERTE (ningún origen funcionaba,
 * ni siquiera con {@code allowed-origins} en {@code "*"}), hasta que un cliente real lo
 * reportó. Spring Boot solo conecta automáticamente el mapa que llena
 * {@code WebMvcConfigurer.addCorsMappings} (verificado leyendo el bytecode de
 * {@code WebMvcAutoConfiguration$EnableWebMvcConfiguration.getCorsConfigurations()}) — un
 * {@code CorsConfigurationSource} suelto necesita que algo lo consuma explícitamente. Acá lo
 * consume un {@link CorsFilter} real, registrado como filtro de servlet (ver
 * {@link #corsFilterRegistration}). Lección para cualquier {@code CorsConfigurationSource}
 * futuro en este ecosistema: sin un {@code CorsFilter} (o {@code addCorsMappings}, o Spring
 * Security) que lo consuma, el bean es letra muerta.</p>
 *
 * <p><b>SEGUNDO INCIDENTE, encontrado escribiendo el test de regresión del primero —
 * {@code request.getServletPath()} no es confiable para hacer path-matching acá.</b> La
 * primera versión de {@link #corsConfigurationSource()} matcheaba contra
 * {@code request.getServletPath()}. Funcionaba contra el Tomcat embebido real (confirmado con
 * curl), pero el test con {@code MockMvc} fallaba: {@code getServletPath()} de
 * {@code MockHttpServletRequest} depende de cómo {@code MockMvc} simula el mapeo del
 * {@code DispatcherServlet} y no siempre refleja la ruta completa de la misma forma que un
 * contenedor real — el patrón nunca matcheaba, {@code corsConfigurationSource()} devolvía
 * {@code null}, y {@code CorsFilter} rechazaba CUALQUIER preflight (incluso de un origen
 * permitido) porque un {@code CorsConfigurationSource} nulo para una ruta que SÍ es preflight
 * se trata como "sin CORS configurado" → rechazo. Cambiado a
 * {@code request.getRequestURI()} — no depende de resolución de mapeo de servlet, se comporta
 * igual en {@code MockMvc} y en Tomcat real (este servicio no tiene {@code server.servlet.
 * context-path}, así que no hace falta restarlo). Moraleja: cualquier lógica de path-matching
 * sobre un {@code HttpServletRequest} en este ecosistema debe preferir {@code getRequestURI()}
 * salvo que haya una razón concreta para necesitar {@code getServletPath()}/{@code getPathInfo()}.</p>
 */
@Configuration
public class WebMvcCorsConfig {

    private static final String PATTERN = "/api/v1/**";
    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    private final MessagingProperties messagingProperties;

    public WebMvcCorsConfig(MessagingProperties messagingProperties) {
        this.messagingProperties = messagingProperties;
    }

    /**
     * Implementación directa de {@link CorsConfigurationSource} (no
     * {@code UrlBasedCorsConfigurationSource}) porque esa clase solo admite registrar una
     * {@link CorsConfiguration} FIJA por patrón — volveríamos a caer en el mismo problema de
     * evaluación única que este bean existe para resolver. Acá cada petición ejecuta el
     * lambda completo, incluida la lectura de {@code MessagingProperties}.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        return request -> PATH_MATCHER.match(PATTERN, request.getRequestURI())
                ? buildConfiguration()
                : null;
    }

    /**
     * Sin esto, {@link #corsConfigurationSource()} no hace nada (ver el incidente documentado
     * arriba). {@code CorsFilter} consulta el {@code CorsConfigurationSource} en cada petición
     * ANTES de que llegue a cualquier otro filtro/handler — responde el preflight OPTIONS por
     * su cuenta sin invocar el resto de la cadena.
     *
     * <p>{@code @Order(HIGHEST_PRECEDENCE)} explícito, envuelto en {@code FilterRegistrationBean}
     * (un {@code @Bean CorsFilter} suelto se registraría con el orden por defecto de Spring Boot,
     * {@code LOWEST_PRECEDENCE} — el mismo que recibe {@code ExecutionAccessLogFilter}, sin
     * ningún orden relativo garantizado entre los dos). Es necesario que CORS corra PRIMERO:
     * un preflight OPTIONS rechazado o resuelto por {@code CorsFilter} nunca debe llegar a
     * {@code ExecutionAccessLogFilter} (ensuciaría el log de accesos con ruido de preflight) ni
     * al controller (el rate limit de {@code OnboardingController.verificarRateLimit} no debe
     * consumir cupo por un preflight, que ni siquiera es la petición real del cliente).</p>
     */
    @Bean
    FilterRegistrationBean<CorsFilter> corsFilterRegistration(CorsConfigurationSource corsConfigurationSource) {
        FilterRegistrationBean<CorsFilter> registration = new FilterRegistrationBean<>(new CorsFilter(corsConfigurationSource));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    private CorsConfiguration buildConfiguration() {
        CorsConfiguration configuration = new CorsConfiguration();
        List<String> allowedOrigins = messagingProperties.getAllowedOrigins();
        configuration.setAllowedOriginPatterns(allowedOrigins);
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setAllowCredentials(false);
        return configuration;
    }
}
