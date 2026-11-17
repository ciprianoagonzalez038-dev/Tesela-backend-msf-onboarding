package com.springboot.cloud.cagr.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.engine.model.PasoResultado;
import com.springboot.cloud.cagr.workflow.messaging.InstanceNotificationService;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.testsupport.FlujoOnboardingPublicadoExtension;

/**
 * Prueba la correccion de la carrera documentada en CLAUDE.md ("Carrera entre WS_NOTIFY y el
 * commit"): la notificacion WS (WS_NOTIFY, via {@link com.springboot.cloud.cagr.workflow.engine.action.handler.WsNotifyHandler})
 * debe publicarse DESPUES de que la transaccion que la origina haga commit, nunca durante.
 *
 * <p>Verificacion determinista sin sleeps ni timing, y sin depender de las banderas internas de
 * Spring (se probo con {@code TransactionSynchronizationManager.isActualTransactionActive()} y
 * resulto ser una señal poco confiable: {@code afterCommit()} corre ANTES de que Spring limpie
 * esa bandera, asi que sigue en {@code true} incluso cuando el commit fisico ya ocurrio — no
 * distingue lo que necesitamos distinguir). En su lugar se espia
 * {@link InstanceNotificationService#notificar} y, en el instante EXACTO de la llamada, se lee el
 * estado del nodo desde una transaccion NUEVA E INDEPENDIENTE ({@code PROPAGATION_REQUIRES_NEW},
 * conexion propia) — exactamente lo que un cliente real haria con un {@code GET} tras recibir el
 * frame STOMP. Si el commit ya ocurrio, esa lectura independiente vera {@code COMPLETADO} (lo que
 * {@code marcarNodoCompletado} aplico ANTES de despachar WS_NOTIFY, en la misma transaccion
 * original); si notificar() corriera todavia dentro de la transaccion original (el bug), esa
 * lectura independiente no veria nada comiteado y seguiria mostrando el estado previo.</p>
 *
 * <p><b>NO {@code @Transactional}</b> a proposito: si la clase fuera transaccional, el rollback
 * automatico de JUnit jamas dispara {@code afterCommit()} (Spring nunca lo invoca en un
 * rollback) — necesitamos un commit real para que la distincion tenga sentido. Limpieza explicita
 * en {@code @AfterEach}, mismo patron que el resto de tests no transaccionales de este proyecto.
 * {@link FlujoOnboardingPublicadoExtension} deja v1 PUBLICADA antes de cada test y la restaura
 * después, siempre — ver su Javadoc.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@ExtendWith(FlujoOnboardingPublicadoExtension.class)
class WorkflowEngineWsNotifyAfterCommitTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private CatalogService catalogService;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @Autowired
    private PrNodoInstanciaRepository prNodoInstanciaRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    private InstanceNotificationService instanceNotificationService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String instanciaId;

    @AfterEach
    void limpiar() {
        if (instanciaId != null) {
            prInstanciaRepository.findById(instanciaId).ifPresent(prInstanciaRepository::delete);
        }
    }

    @Test
    void wsNotifySePublicaDespuesDelCommitNoAntes() throws Exception {
        InstanciaVista vista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        instanciaId = vista.instanciaId();
        PasoResultado resultadoContacto = workflowEngine.enviarPaso(instanciaId, "DATOS_CONTACTO",
                objectMapper.readTree("{\"correo\":\"race@test.com\",\"indicativo\":\"+57\",\"telefono\":\"3009998877\"}"));
        Long nodoInstanciaValidacionId = resultadoContacto.pasoSiguiente().nodoInstanciaId();

        TransactionTemplate transaccionNueva = new TransactionTemplate(transactionManager);
        transaccionNueva.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);

        // Valor inicial deliberadamente "peligroso" (un estado que NUNCA es COMPLETADO): si
        // notificar() nunca se llega a invocar, o si la lectura independiente fallara
        // silenciosamente, el test NO debe pasar por accidente.
        AtomicReference<String> estadoNodoAlNotificar = new AtomicReference<>("NUNCA_SE_LLAMO");
        doAnswer(invocacion -> {
            String estado = transaccionNueva.execute(status -> catalogService.codigoPorId(
                    prNodoInstanciaRepository.findById(nodoInstanciaValidacionId).orElseThrow().getEstadoId()));
            estadoNodoAlNotificar.set(estado);
            return invocacion.callRealMethod();
        }).when(instanceNotificationService).notificar(any(), any(), any());

        workflowEngine.completarEventoExterno(instanciaId, nodoInstanciaValidacionId);

        assertThat(estadoNodoAlNotificar.get())
                .as("al momento de notificar(), una transaccion NUEVA e independiente (conexion propia) ya "
                        + "debe ver el nodo COMPLETADO -- prueba que el commit ya ocurrio antes de publicar, "
                        + "exactamente lo que un cliente real veria con un GET tras recibir el frame STOMP")
                .isEqualTo(CatalogCodes.COMPLETADO);
    }
}
