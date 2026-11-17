package com.springboot.cloud.cagr.workflow.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

/**
 * Publica eventos de una {@code pr_instancia} a quien este suscrito por
 * WebSocket, vía el broker STOMP configurado en {@link WebSocketConfig}.
 *
 * <p><b>Nota de seguridad — pendiente, no implementado:</b> el destino
 * incluye el {@code instanciaId}, que es un UUID no adivinable, pero eso
 * NO es autorizacion. Cualquiera que conozca (o intercepte) ese UUID
 * puede suscribirse hoy sin que nada lo valide. Cuando se implemente
 * seguridad (ver D11 del {@code CLAUDE.md} raiz), hay que agregar un
 * {@code ChannelInterceptor} que, en el mensaje STOMP {@code SUBSCRIBE},
 * valide que el token de sesion del suscriptor corresponda a esa
 * instancia — no implementado en este prompt.</p>
 */
@Service
public class InstanceNotificationService {

    private static final Logger log = LoggerFactory.getLogger(InstanceNotificationService.class);

    private final SimpMessagingTemplate simpMessagingTemplate;

    public InstanceNotificationService(SimpMessagingTemplate simpMessagingTemplate) {
        this.simpMessagingTemplate = simpMessagingTemplate;
    }

    public void notificar(String instanciaId, String evento, Object payload) {
        String destino = "/topic/instancia/" + instanciaId;
        simpMessagingTemplate.convertAndSend(destino, payload);
        log.info("Notificacion WS publicada: instancia='{}' evento='{}' destino='{}'", instanciaId, evento, destino);
    }
}
