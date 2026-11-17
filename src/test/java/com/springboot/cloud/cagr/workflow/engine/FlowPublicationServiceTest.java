package com.springboot.cloud.cagr.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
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
import com.springboot.cloud.cagr.workflow.domain.WfNodoAccion;
import com.springboot.cloud.cagr.workflow.engine.model.PublicacionResultado;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoAccionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;

/**
 * {@code clonarVersion} y {@code publicar} contra el flujo ONBOARDING v1
 * sembrado. Los 7 {@code handler_key} ya tienen implementacion real (ver
 * {@code engine.action.handler}), descubierta por component-scan — R16
 * de {@code FlowValidationService} pasa sin necesidad de stubs. Cada
 * {@code @Test} corre en su propia transaccion con rollback
 * (comportamiento por defecto de Spring Test): ambos parten de la v1 en
 * BORRADOR sin interferir entre si.
 *
 * <p><b>Autocontenida a proposito</b>: no asume que la v1 ambiental ya esta en BORRADOR (puede
 * estar legitimamente PUBLICADA por uso real del sistema, no solo de pruebas) — el
 * {@code @BeforeEach} la fuerza a BORRADOR dentro de la MISMA transaccion que hace rollback al
 * terminar el test, asi que nunca deja el estado real alterado. Antes de esto, esta clase dependia
 * de que otro test la hubiera dejado en BORRADOR de antemano — una asuncion sobre estado ambiental
 * global que se rompe en cuanto la v1 esta genuinamente publicada.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class FlowPublicationServiceTest {

    @Autowired
    private FlowPublicationService flowPublicationService;

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private WfNodoRepository wfNodoRepository;

    @Autowired
    private WfNodoAccionRepository wfNodoAccionRepository;

    @Autowired
    private CatalogService catalogService;

    private Long v1Id() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo("ONBOARDING").orElseThrow();
        // Version 1 especificamente -- NO findTopByFlujoIdOrderByVersionDesc: ese metodo asume
        // que la version mas alta es "la unica real", una asuncion que dejo de sostenerse en
        // cuanto ONBOARDING tuvo una segunda version permanente (RETIRADA, nunca se borra). Con
        // "la mas alta", este helper resolvia a esa version RETIRADA en vez de a la v1 real.
        return wfFlujoVersionRepository.findByFlujoIdAndVersion(flujo.getId(), 1).orElseThrow().getId();
    }

    @BeforeEach
    void asegurarV1EnBorrador() {
        WfFlujoVersion version = wfFlujoVersionRepository.findById(v1Id()).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.BORRADOR));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        version.setPublicadoEn(null);
        version.setPublicadoPor(null);
        wfFlujoVersionRepository.saveAndFlush(version);
    }

    @Test
    void clonarVersionCopiaElArbolCompletoRemapeandoPadres() {
        Long origenId = v1Id();
        List<WfNodo> nodosOrigen = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(origenId);
        List<Long> idsOrigen = nodosOrigen.stream().map(WfNodo::getId).toList();
        List<WfNodoAccion> accionesOrigen = wfNodoAccionRepository.findByNodoIdIn(idsOrigen);
        // Version esperada = la mas alta existente + 1 -- NO un literal fijo (2): ONBOARDING
        // puede legitimamente tener mas de una version ya (nunca se borran), asi que "el
        // siguiente clon es la version 2" dejo de ser cierto en general.
        WfFlujo flujo = wfFlujoRepository.findByCodigo("ONBOARDING").orElseThrow();
        int versionEsperada = wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId())
                .orElseThrow().getVersion() + 1;

        WfFlujoVersion clonada = flowPublicationService.clonarVersion(origenId, "tester", "clon de prueba");

        assertThat(clonada.getVersion()).isEqualTo(versionEsperada);
        assertThat(catalogService.codigoPorId(clonada.getEstadoId())).isEqualTo(CatalogCodes.BORRADOR);

        List<WfNodo> nodosClon = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(clonada.getId());
        assertThat(nodosClon).hasSize(nodosOrigen.size());

        Set<Long> idsOrigenSet = new java.util.HashSet<>(idsOrigen);
        assertThat(nodosClon)
                .filteredOn(n -> n.getNodoPadre() != null)
                .as("ningun nodo_padre_id del clon debe apuntar a un nodo de la version origen")
                .allSatisfy(n -> assertThat(idsOrigenSet).doesNotContain(n.getNodoPadre().getId()));

        List<Long> idsClon = nodosClon.stream().map(WfNodo::getId).collect(Collectors.toList());
        List<WfNodoAccion> accionesClon = wfNodoAccionRepository.findByNodoIdIn(idsClon);
        assertThat(accionesClon).hasSize(accionesOrigen.size());
    }

    @Test
    void publicarCambiaEstadoSegundaPublicacionFallaYPublicarV2RetiraV1() {
        Long v1Id = v1Id();

        PublicacionResultado resultado1 = flowPublicationService.publicar(v1Id, "tester");
        assertThat(resultado1.publicada()).isTrue();

        WfFlujoVersion v1 = wfFlujoVersionRepository.findById(v1Id).orElseThrow();
        assertThat(catalogService.codigoPorId(v1.getEstadoId())).isEqualTo(CatalogCodes.PUBLICADA);
        assertThat(v1.getPublicadoEn()).isNotNull();
        assertThat(v1.getPublicadoPor()).isEqualTo("tester");

        PublicacionResultado resultado2 = flowPublicationService.publicar(v1Id, "tester");
        assertThat(resultado2.publicada()).isFalse();
        assertThat(resultado2.motivoRechazo()).isEqualTo(PublicacionResultado.MotivoRechazo.ESTADO_INVALIDO);

        WfFlujoVersion v2 = flowPublicationService.clonarVersion(v1Id, "tester", "v2 de prueba");
        PublicacionResultado resultado3 = flowPublicationService.publicar(v2.getId(), "tester");
        assertThat(resultado3.publicada()).isTrue();

        WfFlujoVersion v1Recargada = wfFlujoVersionRepository.findById(v1Id).orElseThrow();
        assertThat(catalogService.codigoPorId(v1Recargada.getEstadoId())).isEqualTo(CatalogCodes.RETIRADA);
    }

    // PRIORIDAD 3 de la API administrativa de flujos: crearVersionInicial/crearVersionInicialCopiando
    // se extrajeron del mismo copiarArbol que ya usa clonarVersion (ver
    // clonarVersionCopiaElArbolCompletoRemapeandoPadres arriba, que sigue pasando sin cambios --
    // confirma que el refactor no regresiono ese camino). Los dos tests de abajo cubren los casos
    // NUEVOS: version sin copiar nada, y version de un flujo DISTINTO copiando el arbol de otro.

    private WfFlujo nuevoFlujoDescartable(String codigo) {
        WfFlujo origen = wfFlujoRepository.findByCodigo("ONBOARDING").orElseThrow();
        WfFlujo flujo = new WfFlujo();
        flujo.setCodigo(codigo);
        flujo.setNombre("Flujo de prueba " + codigo);
        flujo.setCatalogoEstadosRootId(origen.getCatalogoEstadosRootId());
        flujo.setActivo(true);
        return wfFlujoRepository.save(flujo);
    }

    @Test
    void crearVersionInicialCreaLaV1EnBorradorSinCopiarNingunNodo() {
        WfFlujo flujoNuevo = nuevoFlujoDescartable("FLUJO_PRUEBA_INICIAL");

        WfFlujoVersion version = flowPublicationService.crearVersionInicial(flujoNuevo, "tester", "version inicial de prueba");

        assertThat(version.getVersion()).isEqualTo(1);
        assertThat(catalogService.codigoPorId(version.getEstadoId())).isEqualTo(CatalogCodes.BORRADOR);
        assertThat(wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(version.getId())).isEmpty();
    }

    @Test
    void crearVersionInicialCopiandoCopiaElArbolDeOtroFlujoCompleto() {
        Long origenId = v1Id();
        List<WfNodo> nodosOrigen = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(origenId);
        WfFlujo flujoNuevo = nuevoFlujoDescartable("FLUJO_PRUEBA_DUPLICADO");

        WfFlujoVersion version = flowPublicationService.crearVersionInicialCopiando(
                flujoNuevo, origenId, "tester", "duplicado de prueba");

        assertThat(version.getVersion()).isEqualTo(1);
        assertThat(version.getFlujo().getId()).isEqualTo(flujoNuevo.getId());
        assertThat(catalogService.codigoPorId(version.getEstadoId())).isEqualTo(CatalogCodes.BORRADOR);

        List<WfNodo> nodosCopiados = wfNodoRepository.findByFlujoVersionIdOrderByNivelAscOrdenAsc(version.getId());
        assertThat(nodosCopiados).hasSize(nodosOrigen.size());
        assertThat(nodosCopiados).extracting(WfNodo::getCodigo)
                .containsExactlyInAnyOrderElementsOf(nodosOrigen.stream().map(WfNodo::getCodigo).toList());

        List<Long> idsCopiados = nodosCopiados.stream().map(WfNodo::getId).toList();
        List<WfNodoAccion> accionesCopiadas = wfNodoAccionRepository.findByNodoIdIn(idsCopiados);
        List<Long> idsOrigen = nodosOrigen.stream().map(WfNodo::getId).toList();
        assertThat(accionesCopiadas).hasSize(wfNodoAccionRepository.findByNodoIdIn(idsOrigen).size());
    }
}
