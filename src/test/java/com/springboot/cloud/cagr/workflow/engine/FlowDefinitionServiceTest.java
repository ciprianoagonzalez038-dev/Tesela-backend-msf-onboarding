package com.springboot.cloud.cagr.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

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
import com.springboot.cloud.cagr.workflow.engine.model.FlowTree;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;

/**
 * PROMPT 1 del CRUD de nodos: prueba que el filtro {@code activo=1} de {@code construirArbol}
 * funciona de verdad (no solo que no rompe nada) — necesita al menos un nodo {@code activo=false}
 * real para ejercitarlo, así que lo pone a mano vía {@code WfNodoRepository} directo sobre un
 * clon descartable de v1, sin esperar a que exista el CRUD (PROMPT 2).
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class FlowDefinitionServiceTest {

    @Autowired
    private FlowDefinitionService flowDefinitionService;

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

    private Long v1Id() {
        WfFlujo flujo = wfFlujoRepository.findByCodigo("ONBOARDING").orElseThrow();
        return wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujo.getId()).orElseThrow().getId();
    }

    @Test
    void unNodoInactivoQuedaFueraDelArbolYDelConteoDePasos() {
        WfFlujoVersion clon = flowPublicationService.clonarVersion(v1Id(), "test", "clon de prueba para filtro activo");

        // Baseline por consulta directa (sin pasar por la cache de cargarArbol todavia) --
        // evita cualquier ambiguedad de cache: esta prueba es sobre el filtro de la query, no
        // sobre invalidarCache (fuera de alcance de este prompt, ver CLAUDE.md).
        List<WfNodo> activosAntes = wfNodoRepository.findByFlujoVersionIdAndActivoTrueOrderByNivelAscOrdenAsc(clon.getId());
        long pasosAntes = activosAntes.stream()
                .filter(n -> CatalogCodes.PASO.equals(catalogService.codigoPorId(n.getTipoNodoId())))
                .count();

        WfNodo nodoOtp = activosAntes.stream()
                .filter(n -> "CODIGO_OTP".equals(n.getCodigo()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("El clon deberia tener un nodo CODIGO_OTP"));

        nodoOtp.setActivo(false);
        wfNodoRepository.saveAndFlush(nodoOtp);

        // Primera (y unica) carga de este id de version en la cache -- refleja el estado ya
        // desactivado, sin ambiguedad de staleness.
        FlowTree tree = flowDefinitionService.cargarArbol(clon.getId());

        assertThat(tree.porCodigo()).as("CODIGO_OTP inactivo no deberia aparecer en el arbol")
                .doesNotContainKey("CODIGO_OTP");
        assertThat(tree.pasos()).as("CODIGO_OTP inactivo no deberia contarse como PASO")
                .hasSize((int) pasosAntes - 1)
                .noneMatch(n -> "CODIGO_OTP".equals(n.getCodigo()));
        assertThat(tree.nodos()).as("CODIGO_OTP inactivo no deberia aparecer en la lista completa de nodos")
                .noneMatch(n -> "CODIGO_OTP".equals(n.getCodigo()));
    }
}
