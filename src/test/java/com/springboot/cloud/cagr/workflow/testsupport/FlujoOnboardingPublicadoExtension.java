package com.springboot.cloud.cagr.workflow.testsupport;

import java.time.LocalDateTime;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;

/**
 * Fixture ÚNICO para "necesito que la v1 de ONBOARDING esté PUBLICADA durante este test, y que
 * quede EXACTAMENTE como estaba al terminar" — hasta ahora copiado a mano en ~12 clases de test
 * no transaccionales, con al menos 5 copias que se saltaban la restauración en silencio ante
 * cualquier excepción anterior (ver CLAUDE.md, "Hallazgo real... — auditoría del bug de limpieza
 * silenciosa"). Un solo lugar, un solo arreglo futuro llega a todos los que usen esta extensión.
 *
 * <p><b>Por qué una {@link org.junit.jupiter.api.extension.Extension} de JUnit 5 y no una clase
 * base ni un {@code @TestConfiguration}</b>: la garantía que hace falta —
 * {@link AfterEachCallback#afterEach} corre SIEMPRE, incluso si {@link #beforeEach} de esta misma
 * extensión, o el {@code @BeforeEach} propio de la clase de test, lanzan una excepción— es un
 * contrato del ciclo de vida de JUnit 5 (las extensiones "envuelven" el `@BeforeEach`/`@Test`/
 * `@AfterEach` propios de la clase, no al revés). Un {@code @TestConfiguration} con un bean
 * helper seguiría dependiendo de que CADA clase lo llame correctamente en su propio
 * `@AfterEach` — no elimina la clase de bug, solo centraliza el texto. Una clase base tiene el
 * mismo problema si el restore y la limpieza de instancia conviven en un solo método heredado
 * (fácil de romper de nuevo), y fuerza herencia simple, que no compone si una clase de test algún
 * día necesita otro mecanismo ortogonal. Una extensión aplicada con {@code @ExtendWith} no fuerza
 * jerarquía, y al vivir en un callback SEPARADO del resto de la limpieza de cada test (que sigue
 * en el {@code @AfterEach} propio de cada clase, ej. borrar la {@code pr_instancia} creada), un
 * fallo en esa limpieza específica de cada clase ya NO puede arrastrar consigo la restauración
 * del estado de la versión — quedan estructuralmente desacopladas.
 *
 * <p>Uso: {@code @ExtendWith(FlujoOnboardingPublicadoExtension.class)} en la clase de test. No
 * expone nada al test — solo dejar la v1 PUBLICADA antes de cada método y restaurada después.
 */
public final class FlujoOnboardingPublicadoExtension implements BeforeEachCallback, AfterEachCallback {

    private static final ExtensionContext.Namespace NAMESPACE =
            ExtensionContext.Namespace.create(FlujoOnboardingPublicadoExtension.class);
    private static final String CODIGO_FLUJO = "ONBOARDING";

    @Override
    public void beforeEach(ExtensionContext context) {
        ApplicationContext springContext = SpringExtension.getApplicationContext(context);
        WfFlujoRepository wfFlujoRepository = springContext.getBean(WfFlujoRepository.class);
        WfFlujoVersionRepository wfFlujoVersionRepository = springContext.getBean(WfFlujoVersionRepository.class);
        CatalogService catalogService = springContext.getBean(CatalogService.class);

        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        // v1 especificamente -- NUNCA findTopByFlujoIdOrderByVersionDesc: ese metodo asume que la
        // version mas alta es "la unica real", falso desde que ONBOARDING puede tener mas de una
        // version (ver CLAUDE.md).
        WfFlujoVersion version = wfFlujoVersionRepository.findByFlujoIdAndVersion(flujo.getId(), 1).orElseThrow();

        // Captura el estado ORIGINAL antes de forzar PUBLICADA -- puede ya estar PUBLICADA de
        // verdad (uso real del sistema, no solo de pruebas). afterEach restaura EXACTAMENTE lo
        // que encontro, nunca asume BORRADOR a ciegas.
        EstadoOriginalVersion original = new EstadoOriginalVersion(
                version.getId(),
                catalogService.codigoPorId(version.getEstadoId()),
                version.getPublicadoEn(),
                version.getPublicadoPor());
        context.getStore(NAMESPACE).put(EstadoOriginalVersion.class, original);

        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, CatalogCodes.PUBLICADA));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        wfFlujoVersionRepository.saveAndFlush(version);
    }

    @Override
    public void afterEach(ExtensionContext context) {
        EstadoOriginalVersion original = context.getStore(NAMESPACE).get(EstadoOriginalVersion.class, EstadoOriginalVersion.class);
        if (original == null) {
            // beforeEach de esta extension nunca llego a guardar nada (exploto antes de la
            // primera linea, ej. el flujo/version no se encontraron) -- nada que restaurar.
            return;
        }

        ApplicationContext springContext = SpringExtension.getApplicationContext(context);
        WfFlujoVersionRepository wfFlujoVersionRepository = springContext.getBean(WfFlujoVersionRepository.class);
        CatalogService catalogService = springContext.getBean(CatalogService.class);

        WfFlujoVersion version = wfFlujoVersionRepository.findById(original.versionId()).orElseThrow();
        version.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_FLUJO_VERSION, original.estadoCodigo()));
        version.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_FLUJO_VERSION));
        version.setPublicadoEn(original.publicadoEn());
        version.setPublicadoPor(original.publicadoPor());
        wfFlujoVersionRepository.saveAndFlush(version);
    }

    private record EstadoOriginalVersion(Long versionId, String estadoCodigo, LocalDateTime publicadoEn, String publicadoPor) {
    }
}
