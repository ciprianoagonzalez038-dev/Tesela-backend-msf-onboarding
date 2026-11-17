package com.springboot.cloud.cagr.workflow.messaging;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * Endpoint STOMP sobre WebSocket ({@code /ws-onboarding}, con SockJS
 * habilitado — necesario para Flutter Web detras de proxies que no dejan
 * pasar upgrades de WebSocket) y broker simple en memoria bajo
 * {@code /topic}. Prefijo de aplicacion {@code /app} (sin uso todavia: el
 * cliente hoy solo se suscribe, no publica).
 *
 * <p><b>IMPORTANTE — el broker simple en memoria NO funciona con
 * multiples instancias del microservicio.</b> Si el cliente esta
 * conectado a la instancia A y el callback del link de correo (u otro
 * evento externo) llega a la instancia B, la notificacion se pierde: cada
 * instancia mantiene su propio broker aislado, no hay relay entre ellas.
 * Antes de escalar horizontalmente hay que migrar a un broker externo
 * (RabbitMQ o Redis, via {@code enableStompBrokerRelay}) o configurar
 * sticky sessions en el gateway. Mientras tanto, el polling del cliente
 * (ver {@code onboarding.correo.titulo} / {@code ui.pollingSegundos} en
 * el seed) es el respaldo OBLIGATORIO — la notificacion WebSocket es una
 * mejora de latencia, nunca la unica via de que el cliente se entere de
 * que un paso avanzo.</p>
 *
 * <p><b>Por qué la CONEXIÓN real no se valida acá con {@code .setAllowedOrigins(...)}, a
 * diferencia de como era antes de la migración a ms-parametrizacion.</b>
 * {@code registerStompEndpoints} corre durante el refresh del {@code ApplicationContext} —
 * ANTES de {@code ApplicationReadyEvent}, momento en el que {@code RemoteConfigServiceImpl}
 * todavía no cargó nada desde ms-parametrizacion. Leer
 * {@code MessagingProperties#getAllowedOrigins()} acá lanza {@code ConfigException} SIEMPRE,
 * en todo arranque — CONFIRMADO con un arranque real (no es una carrera esporádica, es
 * estructuralmente imposible que sea de otra forma en este punto del ciclo de vida de Spring):
 * {@code ConfigException: Parametro 'MENSAJERIA_ORIGENES_PERMITIDOS' no existe...} en
 * {@code WebSocketConfig.registerStompEndpoints}. Por eso la validación real de origen del
 * HANDSHAKE se delega a {@link DynamicOriginHandshakeInterceptor}, que lee la lista vigente en
 * cada intento de conexión — mucho después de que el proceso terminó de arrancar, cuando esa
 * lectura ya es segura. Ahí SÍ queda genuinamente dinámico (mismo resultado que logró
 * {@code WebMvcCorsConfig} para CORS): un cambio de {@code MENSAJERIA_ORIGENES_PERMITIDOS}
 * en ms-parametrizacion se refleja en el SIGUIENTE intento de conexión, sin reiniciar
 * ms-onboarding.</p>
 *
 * <p><b>Excepción — {@code setAllowedOriginPatterns} de ESTE registro (no del handshake) sí
 * necesita un valor no-wildcard aquí, y NO puede ser genuinamente dinámico.</b> Este mismo
 * valor gobierna además el {@code checkOrigin} interno de {@code AbstractSockJsService} —
 * las rutas de metadata de SockJS ({@code /ws-onboarding/info}, etc., NO el handshake real,
 * que sigue protegido por el interceptor de arriba). Con {@code "*"} ahí, esas rutas
 * reflejaban {@code Access-Control-Allow-Origin} para CUALQUIER origen (confirmado: hasta
 * {@code http://evil.com} recibía 200 con el header puesto) — una superficie abierta de más,
 * aunque hoy solo devuelva metadata no sensible. Se investigó una alternativa "perezosa" (una
 * {@code Collection<String>} que releyera {@code ConfigService} en cada iteración en vez de
 * fijar la lista al registrar) para evitar tanto el wildcard como el crash — no es viable: la
 * API pública ({@code StompWebSocketEndpointRegistration.setAllowedOriginPatterns(String...)})
 * solo acepta un arreglo ya resuelto en tiempo de registro, sin ningún punto de extensión para
 * diferir la lectura; llegar a inyectar una colección perezosa requeriría reflexión sobre el
 * {@code SockJsService} interno de Spring, fuera de su API soportada. Se optó por el mismo
 * patrón de <i>fallback</i> ya usado en {@code ConfigServiceCronTrigger}: intenta leer
 * {@code ConfigService} (nunca lo consigue en este punto, pero la estructura queda preparada
 * por si el ciclo de vida de Spring cambia a futuro) y cae a {@link #FALLBACK_ALLOWED_ORIGINS},
 * una fotografía del valor vigente en ms-parametrizacion al momento de escribir esto. A
 * diferencia de CORS y del handshake real, ESTA lista concreta requiere reiniciar
 * ms-onboarding (y actualizar la constante) para reflejar un cambio en ms-parametrizacion —
 * limitación aceptada y documentada, igual que el cron por defecto de los jobs.</p>
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private static final Logger log = LoggerFactory.getLogger(WebSocketConfig.class);

    /**
     * Fotografía del valor de {@code MENSAJERIA_ORIGENES_PERMITIDOS} en ms-parametrizacion
     * al momento de escribir esto (ver PASO B, corrección de CORS) — NO se actualiza sola; un
     * cambio en ms-parametrizacion requiere reflejar el mismo valor acá y reiniciar
     * ms-onboarding para que las rutas de metadata de SockJS dejen de usar el valor viejo. El
     * handshake real de conexión NO depende de esta constante (ver {@link
     * DynamicOriginHandshakeInterceptor}, genuinamente dinámico).
     */
    private static final List<String> FALLBACK_ALLOWED_ORIGINS =
            List.of("http://localhost:5000", "http://localhost:5001");

    private final DynamicOriginHandshakeInterceptor dynamicOriginHandshakeInterceptor;
    private final MessagingProperties messagingProperties;

    public WebSocketConfig(
            DynamicOriginHandshakeInterceptor dynamicOriginHandshakeInterceptor, MessagingProperties messagingProperties) {
        this.dynamicOriginHandshakeInterceptor = dynamicOriginHandshakeInterceptor;
        this.messagingProperties = messagingProperties;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws-onboarding")
                .setAllowedOriginPatterns(allowedOriginsParaMetadataSockJs().toArray(String[]::new))
                .addInterceptors(dynamicOriginHandshakeInterceptor)
                .withSockJS();
    }

    /**
     * Nunca tiene éxito hoy (ver Javadoc de la clase) — la estructura try/catch queda porque es
     * la MISMA forma que {@code ConfigServiceCronTrigger}, no un intento real de "a veces
     * funciona". Documenta la intención (preferir el valor vigente si alguna vez fuera posible
     * leerlo acá) sin fingir que hoy es alcanzable.
     */
    private List<String> allowedOriginsParaMetadataSockJs() {
        try {
            return messagingProperties.getAllowedOrigins();
        } catch (RuntimeException ex) {
            log.warn("No se pudo leer 'MENSAJERIA_ORIGENES_PERMITIDOS' de ConfigService al "
                    + "registrar el endpoint STOMP (esperado en este punto del ciclo de vida) — "
                    + "se usa la fotografía fija {}. Causa: {}", FALLBACK_ALLOWED_ORIGINS, ex.getMessage());
            return FALLBACK_ALLOWED_ORIGINS;
        }
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic");
        registry.setApplicationDestinationPrefixes("/app");
    }
}
