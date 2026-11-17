package com.springboot.cloud.cagr.workflow.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;

/**
 * Salvaguarda REAL (hace fallar el build) de que ONBOARDING tiene exactamente una version
 * PUBLICADA, y es la v1 -- complemento de {@link SuiteIntegrityListener}, que dispara siempre
 * (independiente del orden) pero, verificado en caliente, NO puede fallar el build (ver su
 * Javadoc: una excepcion de {@code TestExecutionListener.testPlanExecutionFinished} queda
 * atrapada y solo logueada por la plataforma JUnit). Un {@code @Test} normal SI hace fallar el
 * build cuando su aserción no se cumple -- esa es la garantia que hace falta acá.
 *
 * <p><b>Limitacion honesta -- orden "mejor esfuerzo", no garantizado</b>: JUnit 5 no garantiza el
 * orden entre CLASES de test (a diferencia de {@code @TestMethodOrder}, que solo ordena METODOS
 * dentro de una misma clase). El prefijo {@code ZZZ_} del nombre de esta clase busca que corra
 * tarde dentro del orden que Surefire use por defecto (alfabetico salvo que se configure
 * {@code -Dsurefire.runOrder} explicitamente) -- una heuristica razonable, NO una garantia
 * formal. Si la suite corre en orden ALEATORIO (ver verificacion en CLAUDE.md), esta clase puede
 * correr antes de que otro test deje residuo, y en ese caso no lo detectaria en esa corrida
 * puntual -- {@link SuiteIntegrityListener} sigue siendo la única señal genuinamente
 * order-independiente, aunque solo diagnostica, no falla el build. Los dos juntos son la mejor
 * cobertura práctica disponible sin agregar un plugin de Maven nuevo solo para esto.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
class ZZZ_SuiteIntegrityTest {

    private static final String CODIGO_FLUJO = "ONBOARDING";
    private static final String PUBLICADA = "PUBLICADA";

    @Autowired
    private WfFlujoRepository wfFlujoRepository;

    @Autowired
    private WfFlujoVersionRepository wfFlujoVersionRepository;

    @Autowired
    private CatalogService catalogService;

    @Test
    void onboardingTieneExactamenteUnaVersionPublicadaYEsLaV1() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo(CODIGO_FLUJO).orElseThrow();
        List<WfFlujoVersion> versiones = wfFlujoVersionRepository.findByFlujoIdOrderByVersionDesc(flujo.getId());

        List<WfFlujoVersion> publicadas = versiones.stream()
                .filter(v -> PUBLICADA.equals(catalogService.codigoPorId(v.getEstadoId())))
                .toList();

        assertThat(publicadas)
                .as("ONBOARDING deberia tener exactamente 1 version PUBLICADA -- si esto falla, "
                        + "algun test dejo residuo sin restaurar el estado de la version (ver CLAUDE.md, "
                        + "'Hallazgo real...'). Versiones encontradas: %s",
                        versiones.stream()
                                .map(v -> "v" + v.getVersion() + "=" + catalogService.codigoPorId(v.getEstadoId()))
                                .toList())
                .hasSize(1);

        assertThat(publicadas.get(0).getVersion())
                .as("La unica version PUBLICADA de ONBOARDING deberia ser la v1")
                .isEqualTo(1);
    }
}
