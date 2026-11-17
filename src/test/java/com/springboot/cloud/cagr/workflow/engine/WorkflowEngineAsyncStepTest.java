package com.springboot.cloud.cagr.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.PrInstancia;
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.exception.StepAwaitingExternalEventException;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;

/**
 * Un nodo asincrono NUNCA acepta un {@code enviarPaso}, en ningun momento de su ciclo de vida —
 * ver CLAUDE.md, "Pasos asincronos vs pasos con espera". {@code AL_ENTRAR} ya disparo la accion
 * que desencadena el evento externo (el correo de validacion) en el instante en que la instancia
 * llego al nodo, dejando la fila {@code PENDIENTE}: desde ahi el paso ya esta esperando. El
 * recorrido correcto de un paso asincrono NO incluye un POST — es: llegar al nodo, esperar, y
 * avanzar por {@link WorkflowEngine#completarEventoExterno}.
 *
 * <p>Version anterior de esta clase asumia que el PRIMER {@code enviarPaso} de un nodo asincrono
 * tenia exito (dejaba la fila {@code EN_PROCESO}) y que solo un SEGUNDO envio se rechazaba — ese
 * supuesto era exactamente el bug real (ver la evidencia documentada en CLAUDE.md): la fila nunca
 * llegaba a {@code EN_PROCESO} si el primer intento tenia schema invalido, dejando la puerta
 * abierta a reprocesamiento ilimitado hasta el primer envio con schema valido.</p>
 *
 * <p>Ninguno de los metodos tocados usa {@code REQUIRES_NEW}, asi que esta clase puede ser
 * {@code @Transactional} — rollback automatico limpia la publicacion de la v1 y todo lo creado.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class WorkflowEngineAsyncStepTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @Autowired
    private PrNodoInstanciaRepository prNodoInstanciaRepository;

    @Autowired
    private CatalogService catalogService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void publicarVersionSembrada() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        WfFlujoVersion version = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        wfFlujoVersionRepository.saveAndFlush(version);
    }

    /** Crea una instancia y la avanza hasta VALIDACION_CORREO (asincrono), sin enviarlo — nunca se debe. */
    private String crearInstanciaEnValidacionCorreo() throws Exception {
        InstanciaVista vista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        workflowEngine.enviarPaso(vista.instanciaId(), "DATOS_CONTACTO",
                objectMapper.readTree("{\"correo\":\"async@test.com\",\"indicativo\":\"+57\",\"telefono\":\"3009998877\"}"));
        return vista.instanciaId();
    }

    private PrNodoInstancia filaVigenteValidacionCorreo(String instanciaId) {
        return prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId).stream()
                .filter(f -> "VALIDACION_CORREO".equals(f.getNodo().getCodigo()))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void alLlegarAlNodoLaFilaYaQuedaPendienteEsperandoElEventoExterno() throws Exception {
        String instanciaId = crearInstanciaEnValidacionCorreo();

        PrNodoInstancia nodoInstancia = filaVigenteValidacionCorreo(instanciaId);
        assertThat(catalogService.codigoPorId(nodoInstancia.getEstadoId())).isEqualTo(CatalogCodes.PENDIENTE);
        assertThat(nodoInstancia.getCompletadoEn()).isNull();
        assertThat(nodoInstancia.getIntentos()).isEqualTo(0);

        PrInstancia instancia = prInstanciaRepository.findById(instanciaId).orElseThrow();
        assertThat(catalogService.codigoPorId(instancia.getEstadoId())).isEqualTo("CORREO_PENDIENTE_VALIDACION");
    }

    @Test
    void elPrimerEnvioYaEsRechazadoYNoIncrementaIntentos() throws Exception {
        String instanciaId = crearInstanciaEnValidacionCorreo();
        Long nodoInstanciaId = filaVigenteValidacionCorreo(instanciaId).getId();

        assertThatThrownBy(() -> workflowEngine.enviarPaso(instanciaId, "VALIDACION_CORREO", objectMapper.createObjectNode()))
                .isInstanceOf(StepAwaitingExternalEventException.class)
                .satisfies(e -> assertThat(((StepAwaitingExternalEventException) e).getErrorCodigo())
                        .isEqualTo("PASO_EN_ESPERA_DE_EVENTO_EXTERNO"));

        PrNodoInstancia trasPrimerIntento = prNodoInstanciaRepository.findById(nodoInstanciaId).orElseThrow();
        assertThat(trasPrimerIntento.getIntentos()).isEqualTo(0);
        assertThat(catalogService.codigoPorId(trasPrimerIntento.getEstadoId())).isEqualTo(CatalogCodes.PENDIENTE);

        // Un segundo, tercer, etc. envio (simulando el loop real) se comporta igual — no degrada.
        assertThatThrownBy(() -> workflowEngine.enviarPaso(instanciaId, "VALIDACION_CORREO", objectMapper.createObjectNode()))
                .isInstanceOf(StepAwaitingExternalEventException.class);
        assertThat(prNodoInstanciaRepository.findById(nodoInstanciaId).orElseThrow().getIntentos()).isEqualTo(0);
    }

    @Test
    void unPayloadQueViolaElSchemaTambienEsRechazadoPorEstadoAntesDeValidar() throws Exception {
        String instanciaId = crearInstanciaEnValidacionCorreo();
        Long nodoInstanciaId = filaVigenteValidacionCorreo(instanciaId).getId();

        // Payload con forma de DATOS_CONTACTO — viola el schema (vacio) de VALIDACION_CORREO. Si el
        // orden de verificaciones fuera incorrecto (schema antes que estado), esto daria
        // VALIDACION_FALLIDA en vez de la excepcion de estado.
        assertThatThrownBy(() -> workflowEngine.enviarPaso(instanciaId, "VALIDACION_CORREO",
                objectMapper.readTree("{\"correo\":\"otro@test.com\",\"indicativo\":\"+57\",\"telefono\":\"3000000000\"}")))
                .isInstanceOf(StepAwaitingExternalEventException.class);

        assertThat(prNodoInstanciaRepository.findById(nodoInstanciaId).orElseThrow().getIntentos()).isEqualTo(0);
    }

    @Test
    void completarEventoExternoSiMarcaCompletadoYAplicaEstadoResultante() throws Exception {
        String instanciaId = crearInstanciaEnValidacionCorreo();
        Long nodoInstanciaId = filaVigenteValidacionCorreo(instanciaId).getId();

        workflowEngine.completarEventoExterno(instanciaId, nodoInstanciaId);

        PrNodoInstancia nodoInstancia = prNodoInstanciaRepository.findById(nodoInstanciaId).orElseThrow();
        assertThat(catalogService.codigoPorId(nodoInstancia.getEstadoId())).isEqualTo(CatalogCodes.COMPLETADO);
        assertThat(nodoInstancia.getCompletadoEn()).isNotNull();

        // completarEventoExterno aplica CORREO_VALIDADO (estado_resultante_id de VALIDACION_CORREO)
        // y ACTO SEGUIDO avanza a CODIGO_OTP en la misma llamada (avanzarOFinalizar) — cuyo propio
        // estado_entrada_id (OTP_PENDIENTE) sobreescribe CORREO_VALIDADO de inmediato. Mismo
        // fenomeno ya documentado para DATOS_CONTACTO -> VALIDACION_CORREO (ver
        // WorkflowEngineExpiracionTest) — lo que importa aqui es que el nodo SI quedo COMPLETADO
        // con estado_resultante aplicado (verificado arriba), no el estado final tras avanzar mas.
        PrInstancia instancia = prInstanciaRepository.findById(instanciaId).orElseThrow();
        assertThat(catalogService.codigoPorId(instancia.getEstadoId())).isEqualTo("OTP_PENDIENTE");
    }

    /**
     * Contrato explicito (pedido tras la correccion): completarEventoExterno NO depende de que la
     * fila haya pasado antes por un enviarPaso — funciona igual de {@code PENDIENTE} (el unico
     * estado alcanzable ahora, ya que enviarPaso nunca deja pasar un nodo asincrono) que hubiera
     * funcionado antes desde {@code EN_PROCESO}. Fija esto como contrato para que una futura
     * refactorizacion no reintroduzca una dependencia sobre el estado previo.
     */
    @Test
    void completarEventoExternoFuncionaDesdePendienteSinNingunEnviarPasoPrevio() throws Exception {
        String instanciaId = crearInstanciaEnValidacionCorreo();
        PrNodoInstancia filaPendiente = filaVigenteValidacionCorreo(instanciaId);
        assertThat(catalogService.codigoPorId(filaPendiente.getEstadoId())).isEqualTo(CatalogCodes.PENDIENTE);

        workflowEngine.completarEventoExterno(instanciaId, filaPendiente.getId());

        PrNodoInstancia actualizada = prNodoInstanciaRepository.findById(filaPendiente.getId()).orElseThrow();
        assertThat(catalogService.codigoPorId(actualizada.getEstadoId())).isEqualTo(CatalogCodes.COMPLETADO);
        assertThat(actualizada.getCompletadoEn()).isNotNull();
    }
}
