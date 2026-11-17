package com.springboot.cloud.cagr.workflow.engine.action.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.engine.action.ActionContext;
import com.springboot.cloud.cagr.workflow.messaging.InstanceNotificationService;

/**
 * El payload publicado por WS_NOTIFY es solo CODIGOS, nunca un id numerico interno (ver
 * CLAUDE.md, "Payload de STOMP expone un id numerico" y "Notificaciones en tiempo real").
 */
@ExtendWith(MockitoExtension.class)
class WsNotifyHandlerTest {

    @Mock
    private InstanceNotificationService instanceNotificationService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void elPayloadPublicadoSoloContieneEventoYNodoSinNingunId() {
        WsNotifyHandler handler = new WsNotifyHandler(instanceNotificationService);
        WfNodo nodo = new WfNodo();
        nodo.setCodigo("VALIDACION_CORREO");
        JsonNode configAccion = objectMapper.createObjectNode().put("evento", "PASO_COMPLETADO");
        ActionContext ctx = new ActionContext(
                "instancia-1", 999L, nodo, configAccion, null, Map.of(), objectMapper.createObjectNode());

        handler.execute(ctx);

        ArgumentCaptor<Object> payloadCaptor = ArgumentCaptor.forClass(Object.class);
        verify(instanceNotificationService).notificar(eq("instancia-1"), eq("PASO_COMPLETADO"), payloadCaptor.capture());

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) payloadCaptor.getValue();
        assertThat(payload).containsOnlyKeys("evento", "nodo");
        assertThat(payload).containsEntry("evento", "PASO_COMPLETADO");
        assertThat(payload).containsEntry("nodo", "VALIDACION_CORREO");
    }

    @Test
    void seDeclaraParaEjecutarseDespuesDelCommit() {
        WsNotifyHandler handler = new WsNotifyHandler(instanceNotificationService);
        assertThat(handler.ejecutarDespuesDelCommit()).isTrue();
    }
}
