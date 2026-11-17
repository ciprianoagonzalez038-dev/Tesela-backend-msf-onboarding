package com.springboot.cloud.cagr.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;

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
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;

/**
 * Reinicio de proceso por identidad (Paso B), probado a traves del camino real: enviar
 * DATOS_CONTACTO dispara {@code IdentityKeysIndexHandler}, que a su vez invoca
 * {@code InstanceRestartService.detectarYReemplazar} — no se llama al servicio directo con un
 * mapa armado a mano, para probar la integracion real, no solo la logica aislada.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class InstanceRestartServiceTest {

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

    private String crearInstanciaYEnviarDatosContacto(String correo, String telefono) throws Exception {
        InstanciaVista vista = workflowEngine.crearInstancia(
                CODIGO_FLUJO, new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));
        workflowEngine.enviarPaso(vista.instanciaId(), "DATOS_CONTACTO",
                objectMapper.readTree("{\"correo\":\"" + correo + "\",\"indicativo\":\"+57\",\"telefono\":\"" + telefono + "\"}"));
        return vista.instanciaId();
    }

    @Test
    void segundaInstanciaConElMismoCorreoMarcaLaPrimeraReemplazadaYQuedaEnlazada() throws Exception {
        String primeraId = crearInstanciaYEnviarDatosContacto("reinicio@test.com", "3001111111");
        String segundaId = crearInstanciaYEnviarDatosContacto("reinicio@test.com", "3002222222");

        PrInstancia primera = prInstanciaRepository.findById(primeraId).orElseThrow();
        assertThat(catalogService.codigoPorId(primera.getEstadoId())).isEqualTo("REEMPLAZADA");

        PrInstancia segunda = prInstanciaRepository.findById(segundaId).orElseThrow();
        assertThat(segunda.getInstanciaReemplazada()).isNotNull();
        assertThat(segunda.getInstanciaReemplazada().getId()).isEqualTo(primeraId);
    }

    @Test
    void unaInstanciaPreviaYaCompletadaNoSeMarcaReemplazada() throws Exception {
        String primeraId = crearInstanciaYEnviarDatosContacto("yacompleta@test.com", "3003333333");
        PrInstancia primera = prInstanciaRepository.findById(primeraId).orElseThrow();
        primera.setEstadoId(catalogService.idPorCodigo("ESTADOS_ONBOARDING", "COMPLETADA"));
        prInstanciaRepository.saveAndFlush(primera);

        String segundaId = crearInstanciaYEnviarDatosContacto("yacompleta@test.com", "3004444444");

        PrInstancia primeraTrasSegundoIntento = prInstanciaRepository.findById(primeraId).orElseThrow();
        assertThat(catalogService.codigoPorId(primeraTrasSegundoIntento.getEstadoId())).isEqualTo("COMPLETADA");

        PrInstancia segunda = prInstanciaRepository.findById(segundaId).orElseThrow();
        assertThat(segunda.getInstanciaReemplazada()).isNull();
    }

    @Test
    void correosYTelefonosDistintosNoSeCruzan() throws Exception {
        String primeraId = crearInstanciaYEnviarDatosContacto("uno@test.com", "3005555555");
        String segundaId = crearInstanciaYEnviarDatosContacto("dos@test.com", "3006666666");

        PrInstancia primera = prInstanciaRepository.findById(primeraId).orElseThrow();
        assertThat(catalogService.codigoPorId(primera.getEstadoId())).isNotEqualTo("REEMPLAZADA");

        PrInstancia segunda = prInstanciaRepository.findById(segundaId).orElseThrow();
        assertThat(segunda.getInstanciaReemplazada()).isNull();
    }
}
