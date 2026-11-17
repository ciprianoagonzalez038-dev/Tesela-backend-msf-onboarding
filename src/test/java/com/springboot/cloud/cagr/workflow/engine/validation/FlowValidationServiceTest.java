package com.springboot.cloud.cagr.workflow.engine.validation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.domain.WfNodoAccion;
import com.springboot.cloud.cagr.workflow.domain.WfTipoPaso;
import com.springboot.cloud.cagr.workflow.engine.FlowPublicationService;
import com.springboot.cloud.cagr.workflow.engine.WfNodoArbolService;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoAccionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfTipoPasoRepository;

/**
 * Corre {@code validarParaPublicacion} contra el flujo ONBOARDING v1
 * sembrado, tal cual esta (sin publicarlo). Los 7 {@code handler_key}
 * configurados ya tienen implementacion real (ver
 * {@code engine.action.handler}), descubierta por el mismo
 * {@code @ComponentScan} que arma este contexto — no hace falta ningun
 * stub. Debe pasar sin ERRORES: si aparece alguno aqui, es una senal
 * real de que el seed tiene un problema que hay que revisar, no un bug
 * de la prueba.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class FlowValidationServiceTest {

    @Autowired
    private FlowValidationService flowValidationService;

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
    private FlowPublicationService flowPublicationService;

    @Autowired
    private WfNodoArbolService wfNodoArbolService;

    private Long v1Id() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo("ONBOARDING").orElseThrow();
        return wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow().getId();
    }

    @Test
    void elFlujoOnboardingV1SembradoNoTieneErroresDeValidacion() {
        ValidationReport reporte = flowValidationService.validarParaPublicacion(v1Id());

        assertThat(reporte.errores())
                .as("La v1 sembrada de ONBOARDING no deberia tener ERRORES de validacion: %s", reporte.errores())
                .isEmpty();
    }

    /**
     * Sin este caso negativo, la regla R16 nunca queda realmente probada:
     * el caso anterior solo demuestra que pasa cuando los 7 stubs existen,
     * no que la regla detecta cuando alguno falta. Se corrompe en memoria
     * (sin persistir fuera de esta transaccion, que hace rollback) el
     * {@code handler_key} de una accion activa real del seed, apuntando a
     * un handler que nadie registra.
     */
    @Test
    void unHandlerKeyInexistenteEsReportadoComoErrorR16() {
        Long v1Id = v1Id();
        List<WfNodo> nodos = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(v1Id);
        List<Long> idsNodos = nodos.stream().map(WfNodo::getId).toList();
        List<WfNodoAccion> acciones = wfNodoAccionRepository.findByNodoIdIn(idsNodos);
        WfNodoAccion accionActiva = acciones.stream()
                .filter(a -> Boolean.TRUE.equals(a.getActivo()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("El seed deberia tener al menos una wf_nodo_accion activa"));

        accionActiva.setHandlerKey("HANDLER_QUE_NO_EXISTE");
        wfNodoAccionRepository.saveAndFlush(accionActiva);

        ValidationReport reporte = flowValidationService.validarParaPublicacion(v1Id);

        assertThat(reporte.errores())
                .as("R16 deberia detectar el handler_key inexistente: %s", reporte.errores())
                .anySatisfy(issue -> {
                    assertThat(issue.regla()).isEqualTo("R16");
                    assertThat(issue.mensaje()).contains("HANDLER_QUE_NO_EXISTE");
                });
    }

    /**
     * Mismo patron que {@link #unHandlerKeyInexistenteEsReportadoComoErrorR16()} — corrompe en
     * memoria (sin persistir fuera de esta transaccion) el {@code render_key} de un nodo PASO
     * real del seed, apuntando a uno que no existe en {@code wf_tipo_paso}.
     */
    @Test
    void unRenderKeyInexistenteEsReportadoComoErrorR22() {
        Long v1Id = v1Id();
        List<WfNodo> nodos = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(v1Id);
        WfNodo nodoPaso = nodos.stream()
                .filter(n -> n.getRenderKey() != null)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("El seed deberia tener al menos un nodo PASO con render_key"));

        nodoPaso.setRenderKey("RENDER_KEY_QUE_NO_EXISTE");
        wfNodoRepository.saveAndFlush(nodoPaso);

        ValidationReport reporte = flowValidationService.validarParaPublicacion(v1Id);

        assertThat(reporte.errores())
                .as("R22 deberia detectar el render_key inexistente: %s", reporte.errores())
                .anySatisfy(issue -> {
                    assertThat(issue.regla()).isEqualTo("R22");
                    assertThat(issue.mensaje()).contains("RENDER_KEY_QUE_NO_EXISTE");
                });
    }

    /**
     * Corrompe en memoria el flag {@code asincrono} del unico nodo PASO real que es asincrono
     * (VALIDACION_CORREO, render_key {@code email_link_wait}) para que deje de coincidir con
     * {@code wf_tipo_paso.asincrono} de su tipo — R23 debe detectarlo.
     */
    @Test
    void unAsincronoQueNoCoincideConElTipoEsReportadoComoErrorR23() {
        Long v1Id = v1Id();
        List<WfNodo> nodos = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(v1Id);
        WfNodo nodoAsincrono = nodos.stream()
                .filter(n -> Boolean.TRUE.equals(n.getAsincrono()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("El seed deberia tener al menos un nodo PASO asincrono"));

        nodoAsincrono.setAsincrono(false);
        wfNodoRepository.saveAndFlush(nodoAsincrono);

        ValidationReport reporte = flowValidationService.validarParaPublicacion(v1Id);

        assertThat(reporte.errores())
                .as("R23 deberia detectar la inconsistencia de asincrono: %s", reporte.errores())
                .anySatisfy(issue -> {
                    assertThat(issue.regla()).isEqualTo("R23");
                    assertThat(issue.mensaje()).contains(nodoAsincrono.getCodigo());
                });
    }

    /**
     * R24 en severidad ERROR: necesita una versión en BORRADOR (v1 está PUBLICADA, ahí R24 sería
     * WARNING — ver diseño de severidad condicional en {@code FlowValidationService}). Clona v1
     * (queda en BORRADOR) y corrompe en memoria el {@code schema_salida} de un nodo copiado para
     * que ya no coincida con el {@code schema_salida_json} de su tipo.
     */
    @Test
    void unSchemaSalidaDistintoAlDelTipoEsReportadoComoErrorR24EnBorrador() {
        WfFlujoVersion clon = flowPublicationService.clonarVersion(v1Id(), "test", "clon de prueba para R24");

        List<WfNodo> nodosClon = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(clon.getId());
        WfNodo nodoOtp = nodosClon.stream()
                .filter(n -> "otp_input".equals(n.getRenderKey()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("El clon deberia tener un nodo con render_key otp_input"));

        nodoOtp.setSchemaSalida("{\"type\":\"object\",\"additionalProperties\":false}");
        wfNodoRepository.saveAndFlush(nodoOtp);

        ValidationReport reporte = flowValidationService.validarParaPublicacion(clon.getId());

        assertThat(reporte.errores())
                .as("R24 deberia detectar el schema_salida desincronizado en un BORRADOR: %s", reporte.errores())
                .anySatisfy(issue -> {
                    assertThat(issue.regla()).isEqualTo("R24");
                    assertThat(issue.mensaje()).contains(nodoOtp.getCodigo()).contains("antes de publicar");
                });
    }

    /**
     * Con {@code schema_configurable=1} el schema es cosa del nodo, no del catálogo — R24 no debe
     * evaluarse aunque el schema del nodo sea distinto de cualquier cosa. Flip temporal de
     * {@code wf_tipo_paso.schema_configurable} para {@code otp_input} dentro de esta misma
     * transacción (rollback automático al final del test, nunca se persiste de verdad).
     */
    @Test
    void unTipoConSchemaConfigurableNoDisparaR24() {
        WfTipoPaso tipoOtp = wfTipoPasoRepository.findByRenderKey("otp_input").orElseThrow();
        tipoOtp.setSchemaConfigurable(true);
        tipoOtp.setSchemaSalidaJson(null); // mismo CHECK que protege el modelo real: configurable=1 exige schema NULL
        wfTipoPasoRepository.saveAndFlush(tipoOtp);

        Long v1Id = v1Id();
        List<WfNodo> nodos = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(v1Id);
        WfNodo nodoOtp = nodos.stream()
                .filter(n -> "otp_input".equals(n.getRenderKey()))
                .findFirst()
                .orElseThrow();
        nodoOtp.setSchemaSalida("{\"type\":\"object\",\"additionalProperties\":false}");
        wfNodoRepository.saveAndFlush(nodoOtp);

        ValidationReport reporte = flowValidationService.validarParaPublicacion(v1Id);

        assertThat(reporte.errores()).as("R24 no deberia dispararse para un tipo schema_configurable=1: %s", reporte.errores())
                .noneMatch(issue -> "R24".equals(issue.regla()) && nodoOtp.getCodigo().equals(issue.contexto()));
        assertThat(reporte.warnings()).as("R24 no deberia dispararse (ni como warning) para un tipo schema_configurable=1: %s", reporte.warnings())
                .noneMatch(issue -> "R24".equals(issue.regla()) && nodoOtp.getCodigo().equals(issue.contexto()));
    }

    /**
     * R27, caso "el nodo y el tipo no coinciden" -- hermana directa del test de R24 de arriba,
     * mismo mecanismo (clon en BORRADOR, corrompe en memoria un valor congelado del nodo).
     * Corrompe {@code estadoResultanteId} de OTP_INPUT para que apunte a un estado real de otro
     * nodo (CONTACTO_REGISTRADO) en vez del suyo propio (OTP_VERIFICADO) -- un id valido, solo
     * que no es el que el tipo declara.
     */
    @Test
    void unEstadoResultanteDistintoAlDelTipoEsReportadoComoErrorR27EnBorrador() {
        WfFlujoVersion clon = flowPublicationService.clonarVersion(v1Id(), "test", "clon de prueba para R27");
        List<WfNodo> nodosClon = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(clon.getId());

        WfNodo nodoOtp = nodosClon.stream()
                .filter(n -> "otp_input".equals(n.getRenderKey()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("El clon deberia tener un nodo con render_key otp_input"));
        WfNodo nodoContacto = nodosClon.stream()
                .filter(n -> "contact_form".equals(n.getRenderKey()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("El clon deberia tener un nodo con render_key contact_form"));

        nodoOtp.setEstadoResultanteId(nodoContacto.getEstadoResultanteId());
        wfNodoRepository.saveAndFlush(nodoOtp);

        ValidationReport reporte = flowValidationService.validarParaPublicacion(clon.getId());

        assertThat(reporte.errores())
                .as("R27 deberia detectar el estado_resultante desincronizado en un BORRADOR: %s", reporte.errores())
                .anySatisfy(issue -> {
                    assertThat(issue.regla()).isEqualTo("R27");
                    assertThat(issue.mensaje()).contains(nodoOtp.getCodigo()).contains("Recree el nodo");
                });
    }

    /**
     * R27, caso DISTINTO -- "el catalogo perdio un codigo que el tipo necesita", no "el nodo y el
     * tipo no coinciden". Corrompe en memoria (nunca se persiste, rollback automatico)
     * {@code wf_tipo_paso.estado_resultante_codigo} de {@code otp_input} para que apunte a un
     * codigo que NO existe en el catalogo ESTADOS_ONBOARDING -- el nodo real conserva su
     * {@code estado_resultante_id} intacto y valido: el problema esta en el catalogo del TIPO,
     * no en el nodo. El mensaje debe distinguirse explicitamente del caso anterior (no debe decir
     * "Recree el nodo").
     */
    @Test
    void unCodigoDeTipoQueNoExisteEnElCatalogoDelFlujoEsReportadoComoErrorR27DistintoDelDesajuste() {
        WfFlujoVersion clon = flowPublicationService.clonarVersion(v1Id(), "test", "clon de prueba para R27 catalogo");

        WfTipoPaso tipoOtp = wfTipoPasoRepository.findByRenderKey("otp_input").orElseThrow();
        String codigoOriginal = tipoOtp.getEstadoResultanteCodigo();
        tipoOtp.setEstadoResultanteCodigo("CODIGO_QUE_NO_EXISTE_EN_EL_CATALOGO");
        wfTipoPasoRepository.saveAndFlush(tipoOtp);

        List<WfNodo> nodosClon = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(clon.getId());
        WfNodo nodoOtp = nodosClon.stream()
                .filter(n -> "otp_input".equals(n.getRenderKey()))
                .findFirst()
                .orElseThrow();

        ValidationReport reporte = flowValidationService.validarParaPublicacion(clon.getId());

        assertThat(reporte.errores())
                .as("R27 deberia detectar que el catalogo del flujo no tiene el codigo que el tipo pide: %s", reporte.errores())
                .anySatisfy(issue -> {
                    assertThat(issue.regla()).isEqualTo("R27");
                    assertThat(issue.mensaje())
                            .contains("CODIGO_QUE_NO_EXISTE_EN_EL_CATALOGO")
                            .contains("catalogo perdio un codigo")
                            .doesNotContain("Recree el nodo")
                            .as("el mensaje debe distinguirse del caso 'nodo y tipo no coinciden' (%s)", codigoOriginal);
                });

        // Confirma que la corrupcion fue solo del TIPO -- el nodo real nunca se toco.
        assertThat(nodoOtp.getEstadoResultanteId()).isNotNull();
    }

    /**
     * PROMPT 1 del CRUD de nodos (filtro transversal de {@code activo}): desactiva a mano (sobre
     * un clon descartable) el único hijo de {@code SEGURIDAD}
     * (`CONSENTIMIENTO_BIOMETRICO`) — el {@code GRUPO} queda sin ningún hijo ACTIVO. R10 debe
     * detectarlo, sin que la regla misma haya cambiado una sola línea: alcanza con que la lista
     * de nodos que recibe ya venga filtrada por {@code activo=1} en el origen.
     */
    @Test
    void unGrupoSinHijosActivosEsReportadoComoErrorR10() {
        WfFlujoVersion clon = flowPublicationService.clonarVersion(v1Id(), "test", "clon de prueba para R10/activo");

        List<WfNodo> nodosClon = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(clon.getId());
        WfNodo consentimiento = nodosClon.stream()
                .filter(n -> "CONSENTIMIENTO_BIOMETRICO".equals(n.getCodigo()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("El clon deberia tener un nodo CONSENTIMIENTO_BIOMETRICO"));

        consentimiento.setActivo(false);
        wfNodoRepository.saveAndFlush(consentimiento);

        ValidationReport reporte = flowValidationService.validarParaPublicacion(clon.getId());

        assertThat(reporte.errores())
                .as("R10 deberia detectar que SEGURIDAD se quedo sin hijos activos: %s", reporte.errores())
                .anySatisfy(issue -> {
                    assertThat(issue.regla()).isEqualTo("R10");
                    assertThat(issue.mensaje()).contains("SEGURIDAD");
                });
    }

    /** CAPA 3 del CRUD de acciones (R25): sobre un clon, desactiva la unica accion PROCESS_CONSOLIDATE de BIENVENIDA (el ultimo paso real de v1). */
    @Test
    void quitarProcessConsolidateDelUltimoPasoEsReportadoComoErrorR25() {
        WfFlujoVersion clon = flowPublicationService.clonarVersion(v1Id(), "test", "clon de prueba para R25");
        WfNodo bienvenida = wfNodoRepository.findByFlujoVersionIdAndCodigo(clon.getId(), "BIENVENIDA").orElseThrow();
        WfNodoAccion consolidacion = wfNodoAccionRepository.findByNodoIdOrderByOrdenAsc(bienvenida.getId()).stream()
                .filter(a -> "PROCESS_CONSOLIDATE".equals(a.getHandlerKey()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("BIENVENIDA deberia tener una accion PROCESS_CONSOLIDATE en el seed"));

        consolidacion.setActivo(false);
        wfNodoAccionRepository.saveAndFlush(consolidacion);

        ValidationReport reporte = flowValidationService.validarParaPublicacion(clon.getId());

        assertThat(reporte.errores())
                .as("R25 deberia detectar que el ultimo paso quedo sin PROCESS_CONSOLIDATE: %s", reporte.errores())
                .anySatisfy(issue -> {
                    assertThat(issue.regla()).isEqualTo("R25");
                    assertThat(issue.mensaje()).contains("BIENVENIDA");
                    assertThat(issue.mensaje()).contains("PROCESS_CONSOLIDATE");
                });
    }

    /**
     * CAPA 3 (R25) — caso que motivo tratar esto como regla de validacion y no como automatismo
     * atado a "soy el ultimo nodo": mueve CODIGO_OTP (que no tiene PROCESS_CONSOLIDATE, tiene
     * OTP_SEND/OTP_VERIFY) para que quede como hijo de CIERRE, DESPUES de BIENVENIDA en el
     * recorrido en profundidad — pasa a ser el nuevo ultimo PASO, y R25 debe dispararse sobre EL,
     * no sobre BIENVENIDA (que sigue teniendo su propio PROCESS_CONSOLIDATE intacto, simplemente
     * ya no es el ultimo). CODIGO_OTP se elige porque moverlo no deja a CONTACTO (su padre
     * origen) sin hijos activos -- CONTACTO tiene otros dos (DATOS_CONTACTO, VALIDACION_CORREO) --
     * a diferencia de CONSENTIMIENTO_BIOMETRICO, el unico hijo de SEGURIDAD, cuyo movimiento
     * {@code WfNodoArbolService} rechaza por diseno (ver CLAUDE.md, "CRUD de nodos").
     */
    @Test
    void moverElUltimoPasoDisparaR25SobreElNuevoUltimo() {
        WfFlujoVersion clon = flowPublicationService.clonarVersion(v1Id(), "test", "clon de prueba para R25 con mover");

        wfNodoArbolService.mover(clon.getId(), "CODIGO_OTP", "CIERRE");

        ValidationReport reporte = flowValidationService.validarParaPublicacion(clon.getId());

        assertThat(reporte.errores())
                .as("R25 deberia dispararse sobre CODIGO_OTP, el nuevo ultimo paso: %s", reporte.errores())
                .anySatisfy(issue -> {
                    assertThat(issue.regla()).isEqualTo("R25");
                    assertThat(issue.mensaje()).contains("CODIGO_OTP");
                });
        assertThat(reporte.errores())
                .as("BIENVENIDA ya no es el ultimo paso: R25 no deberia mencionarla")
                .noneSatisfy(issue -> {
                    assertThat(issue.regla()).isEqualTo("R25");
                    assertThat(issue.contexto()).isEqualTo("BIENVENIDA");
                });
    }

    /** CAPA 3 del CRUD de acciones (R26): sobre un clon, desactiva la unica accion IDENTITY_KEYS_INDEX de DATOS_CONTACTO (que declara claves_identidad en su config_json). */
    @Test
    void unNodoConClavesIdentidadSinIdentityKeysIndexEsReportadoComoErrorR26() {
        WfFlujoVersion clon = flowPublicationService.clonarVersion(v1Id(), "test", "clon de prueba para R26");
        WfNodo datosContacto = wfNodoRepository.findByFlujoVersionIdAndCodigo(clon.getId(), "DATOS_CONTACTO").orElseThrow();
        WfNodoAccion indexado = wfNodoAccionRepository.findByNodoIdOrderByOrdenAsc(datosContacto.getId()).stream()
                .filter(a -> "IDENTITY_KEYS_INDEX".equals(a.getHandlerKey()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("DATOS_CONTACTO deberia tener una accion IDENTITY_KEYS_INDEX en el seed"));

        indexado.setActivo(false);
        wfNodoAccionRepository.saveAndFlush(indexado);

        ValidationReport reporte = flowValidationService.validarParaPublicacion(clon.getId());

        assertThat(reporte.errores())
                .as("R26 deberia detectar que DATOS_CONTACTO declara claves_identidad sin IDENTITY_KEYS_INDEX activa: %s",
                        reporte.errores())
                .anySatisfy(issue -> {
                    assertThat(issue.regla()).isEqualTo("R26");
                    assertThat(issue.mensaje()).contains("DATOS_CONTACTO");
                    assertThat(issue.mensaje()).contains("IDENTITY_KEYS_INDEX");
                });
    }
}
