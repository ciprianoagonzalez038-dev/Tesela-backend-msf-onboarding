package com.springboot.cloud.cagr.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.exception.NodoOperacionInvalidaException;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;

/**
 * PROMPT 2 del CRUD de nodos: recalculo puro de {@code WfNodoArbolService}. Todos los casos
 * operan sobre un clon descartable de v1 (mismo patron que {@code FlowDefinitionServiceTest}
 * del Prompt 1) -- nunca sobre v1 real.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class WfNodoArbolServiceTest {

    @Autowired
    private WfNodoArbolService wfNodoArbolService;

    @Autowired
    private FlowPublicationService flowPublicationService;

    @Autowired
    private WfNodoRepository wfNodoRepository;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private CatalogService catalogService;

    private Long clonId;

    @BeforeEach
    void clonarV1() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo("ONBOARDING").orElseThrow();
        Long v1Id = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow().getId();
        WfFlujoVersion clon = flowPublicationService.clonarVersion(v1Id, "test", "clon de prueba WfNodoArbolService");
        clonId = clon.getId();
    }

    private WfNodo nodo(String codigo) {
        return wfNodoRepository.findByFlujoVersionIdAndCodigo(clonId, codigo).orElseThrow();
    }

    private WfNodo nuevoGrupo(String codigo) {
        WfNodo n = new WfNodo();
        n.setCodigo(codigo);
        n.setTipoNodoId(catalogService.idPorCodigo(CatalogCodes.TIPOS_NODO, CatalogCodes.GRUPO));
        n.setTipoNodoRootId(catalogService.idRaiz(CatalogCodes.TIPOS_NODO));
        n.setNombre(codigo);
        n.setObligatorio(true);
        n.setAsincrono(false);
        n.setConfigJson("{}");
        return n;
    }

    @Nested
    class Insertar {

        @Test
        void agregaAlFinalDeLosHermanosActivosConRutaYNivelCorrectos() {
            WfNodo uno = wfNodoArbolService.insertar(clonId, "CONTACTO", nuevoGrupo("NUEVO_UNO"));
            WfNodo dos = wfNodoArbolService.insertar(clonId, "CONTACTO", nuevoGrupo("NUEVO_DOS"));

            assertThat(uno.getOrden()).isEqualTo(4); // CONTACTO ya tenia 3 hijos activos
            assertThat(uno.getRuta()).isEqualTo("/contacto/nuevo_uno");
            assertThat(uno.getNivel()).isEqualTo((short) 2);
            assertThat(dos.getOrden()).isEqualTo(5);
        }

        @Test
        void rechazaPadreDeTipoPaso() {
            assertThatThrownBy(() -> wfNodoArbolService.insertar(clonId, "CODIGO_OTP", nuevoGrupo("X")))
                    .isInstanceOf(NodoOperacionInvalidaException.class)
                    .extracting(ex -> ((NodoOperacionInvalidaException) ex).getCodigo())
                    .isEqualTo(NodoOperacionInvalidaException.PADRE_ES_PASO);
        }

        @Test
        void rechazaCodigoDuplicado() {
            assertThatThrownBy(() -> wfNodoArbolService.insertar(clonId, "CONTACTO", nuevoGrupo("CODIGO_OTP")))
                    .isInstanceOf(NodoOperacionInvalidaException.class)
                    .extracting(ex -> ((NodoOperacionInvalidaException) ex).getCodigo())
                    .isEqualTo(NodoOperacionInvalidaException.CODIGO_DUPLICADO);
        }
    }

    @Nested
    class Mover {

        @Test
        void moverUnGrupoConHijosRecalculaTodoElSubarbolYRenumeraAmbosLadosDelMovimiento() {
            WfNodo contacto = wfNodoArbolService.mover(clonId, "CONTACTO", "CIERRE");

            assertThat(contacto.getRuta()).isEqualTo("/cierre/contacto");
            assertThat(contacto.getNivel()).isEqualTo((short) 2);
            assertThat(contacto.getOrden()).isEqualTo(2); // BIENVENIDA ya ocupaba el 1 en CIERRE

            assertThat(nodo("DATOS_CONTACTO").getRuta()).isEqualTo("/cierre/contacto/datos_contacto");
            assertThat(nodo("DATOS_CONTACTO").getNivel()).isEqualTo((short) 3);
            assertThat(nodo("VALIDACION_CORREO").getRuta()).isEqualTo("/cierre/contacto/validacion_correo");
            assertThat(nodo("CODIGO_OTP").getRuta()).isEqualTo("/cierre/contacto/codigo_otp");

            // ROOT perdio a CONTACTO: SEGURIDAD y CIERRE se renumeran consecutivos desde 1.
            assertThat(nodo("SEGURIDAD").getOrden()).isEqualTo(1);
            assertThat(nodo("CIERRE").getOrden()).isEqualTo(2);
        }

        @Test
        void rechazaMoverUnNodoASiMismo() {
            assertThatThrownBy(() -> wfNodoArbolService.mover(clonId, "CONTACTO", "CONTACTO"))
                    .isInstanceOf(NodoOperacionInvalidaException.class)
                    .extracting(ex -> ((NodoOperacionInvalidaException) ex).getCodigo())
                    .isEqualTo(NodoOperacionInvalidaException.CICLO_MOVIMIENTO);
        }

        @Test
        void rechazaMoverUnNodoDentroDeSuPropioSubarbol() {
            assertThatThrownBy(() -> wfNodoArbolService.mover(clonId, "CONTACTO", "DATOS_CONTACTO"))
                    .isInstanceOf(NodoOperacionInvalidaException.class)
                    .extracting(ex -> ((NodoOperacionInvalidaException) ex).getCodigo())
                    .isEqualTo(NodoOperacionInvalidaException.CICLO_MOVIMIENTO);
        }

        @Test
        void rechazaMoverElUltimoHijoActivoDeUnGrupoDejandoloVacio() {
            assertThatThrownBy(() -> wfNodoArbolService.mover(clonId, "CONSENTIMIENTO_BIOMETRICO", "CIERRE"))
                    .isInstanceOf(NodoOperacionInvalidaException.class)
                    .extracting(ex -> ((NodoOperacionInvalidaException) ex).getCodigo())
                    .isEqualTo(NodoOperacionInvalidaException.GRUPO_SIN_HIJOS_ACTIVOS);
        }

        @Test
        void rechazaMoverBajoUnPadreInactivo() {
            WfNodo cierre = nodo("CIERRE");
            cierre.setActivo(false);
            wfNodoRepository.saveAndFlush(cierre);

            assertThatThrownBy(() -> wfNodoArbolService.mover(clonId, "CODIGO_OTP", "CIERRE"))
                    .isInstanceOf(NodoOperacionInvalidaException.class)
                    .extracting(ex -> ((NodoOperacionInvalidaException) ex).getCodigo())
                    .isEqualTo(NodoOperacionInvalidaException.PADRE_INACTIVO);
        }
    }

    @Nested
    class Desactivar {

        @Test
        void rechazaDesactivarElUltimoHijoActivoDeUnGrupo() {
            assertThatThrownBy(() -> wfNodoArbolService.desactivar(clonId, "CONSENTIMIENTO_BIOMETRICO"))
                    .isInstanceOf(NodoOperacionInvalidaException.class)
                    .extracting(ex -> ((NodoOperacionInvalidaException) ex).getCodigo())
                    .isEqualTo(NodoOperacionInvalidaException.GRUPO_SIN_HIJOS_ACTIVOS);
        }

        @Test
        void rechazaDesactivarUnGrupoQueTodaviaTieneHijosActivos() {
            assertThatThrownBy(() -> wfNodoArbolService.desactivar(clonId, "CONTACTO"))
                    .isInstanceOf(NodoOperacionInvalidaException.class)
                    .extracting(ex -> ((NodoOperacionInvalidaException) ex).getCodigo())
                    .isEqualTo(NodoOperacionInvalidaException.GRUPO_CON_HIJOS_ACTIVOS);
        }

        @Test
        void desactivaUnPasoYRenumeraLosHermanosActivosRestantes() {
            WfNodo desactivado = wfNodoArbolService.desactivar(clonId, "VALIDACION_CORREO");

            assertThat(desactivado.getActivo()).isFalse();
            assertThat(desactivado.getOrden()).isEqualTo(2); // congelado, no se renumera a si mismo
            assertThat(nodo("DATOS_CONTACTO").getOrden()).isEqualTo(1);
            assertThat(nodo("CODIGO_OTP").getOrden()).isEqualTo(2); // era 3, se renumera al hueco
            assertThat(wfNodoRepository.findByNodoPadreIdAndActivoTrueOrderByOrdenAsc(nodo("CONTACTO").getId()))
                    .hasSize(2);
        }
    }

    @Nested
    class Reactivar {

        @Test
        void reactivaAlFinalDeLosHermanosActivosDelPadre() {
            wfNodoArbolService.desactivar(clonId, "DATOS_CONTACTO");
            WfNodo reactivado = wfNodoArbolService.reactivar(clonId, "DATOS_CONTACTO");

            assertThat(reactivado.getActivo()).isTrue();
            // Tras desactivar DATOS_CONTACTO, VALIDACION_CORREO y CODIGO_OTP se renumeraron a 1 y 2;
            // al reactivar, DATOS_CONTACTO va al final: orden 3 (su orden congelado, 1, ya no significa nada).
            assertThat(reactivado.getOrden()).isEqualTo(3);
            assertThat(nodo("VALIDACION_CORREO").getOrden()).isEqualTo(1);
            assertThat(nodo("CODIGO_OTP").getOrden()).isEqualTo(2);
        }

        @Test
        void rechazaReactivarUnNodoCuyoPadreEstaInactivo() {
            // Padre Y nodo inactivos por manipulacion directa (mismo patron que
            // FlowDefinitionServiceTest del Prompt 1): el servicio en si nunca deja un GRUPO con
            // hijos activos en este estado (rechazarSiEsGrupoConHijosActivos/UltimoHijoActivo lo
            // impiden en todos los caminos de escritura), pero este rechazo es defensa en
            // profundidad para datos que puedan llegar a este estado por otra via (ver CLAUDE.md,
            // "CRUD de nodos"). Sin desactivar tambien CONSENTIMIENTO_BIOMETRICO, reactivar()
            // seria un no-op (early-return "ya estaba activo") y nunca llegaria a chequear el padre.
            WfNodo padre = nodo("SEGURIDAD");
            padre.setActivo(false);
            wfNodoRepository.saveAndFlush(padre);
            WfNodo hijo = nodo("CONSENTIMIENTO_BIOMETRICO");
            hijo.setActivo(false);
            wfNodoRepository.saveAndFlush(hijo);

            assertThatThrownBy(() -> wfNodoArbolService.reactivar(clonId, "CONSENTIMIENTO_BIOMETRICO"))
                    .isInstanceOf(NodoOperacionInvalidaException.class)
                    .extracting(ex -> ((NodoOperacionInvalidaException) ex).getCodigo())
                    .isEqualTo(NodoOperacionInvalidaException.PADRE_INACTIVO);
        }
    }

    @Nested
    class Reordenar {

        @Test
        void reordenaSinHuecosSegunLaListaPedida() {
            List<WfNodo> reordenados = wfNodoArbolService.reordenar(
                    clonId, "CONTACTO", List.of("CODIGO_OTP", "VALIDACION_CORREO", "DATOS_CONTACTO"));

            assertThat(reordenados).extracting(WfNodo::getCodigo)
                    .containsExactly("CODIGO_OTP", "VALIDACION_CORREO", "DATOS_CONTACTO");
            assertThat(nodo("CODIGO_OTP").getOrden()).isEqualTo(1);
            assertThat(nodo("VALIDACION_CORREO").getOrden()).isEqualTo(2);
            assertThat(nodo("DATOS_CONTACTO").getOrden()).isEqualTo(3);
        }

        @Test
        void rechazaUnaListaQueOmiteUnHijoActivo() {
            assertThatThrownBy(() -> wfNodoArbolService.reordenar(
                    clonId, "CONTACTO", List.of("CODIGO_OTP", "VALIDACION_CORREO")))
                    .isInstanceOf(NodoOperacionInvalidaException.class)
                    .extracting(ex -> ((NodoOperacionInvalidaException) ex).getCodigo())
                    .isEqualTo(NodoOperacionInvalidaException.REORDEN_INVALIDO);
        }
    }
}
