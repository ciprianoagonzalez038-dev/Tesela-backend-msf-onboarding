package com.springboot.cloud.cagr.ms_onboarding;

import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Sanity-check: verifica que el contexto Spring arranca correctamente.
 *
 * <p>Ya NO excluye DataSource/JPA: el motor de workflow ({@code catalog},
 * {@code engine}) tiene beans (ej. {@code CatalogService}) que necesitan un
 * {@code JdbcTemplate}/{@code DataSource} real para construirse en
 * {@code @PostConstruct}, así que excluir esas auto-configuraciones ya no
 * produce un contexto valido — requiere la misma base de datos real que
 * {@code WorkflowEngineOnboardingFlowTest}.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
class MsOnboardingApplicationTests {

    @Test
    void contextLoads() {
        // Si el contexto arranca sin excepción, el test pasa.
    }
}
