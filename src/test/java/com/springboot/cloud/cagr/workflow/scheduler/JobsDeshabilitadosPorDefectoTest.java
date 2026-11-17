package com.springboot.cloud.cagr.workflow.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.domain.PrIdempotencia;
import com.springboot.cloud.cagr.workflow.repository.PrIdempotenciaRepository;

/**
 * Bajo el perfil {@code local} (sin overrides), los 4 jobs quedan {@code enabled=false} por
 * defecto (ver {@code application-local.properties}) — este test lo verifica de forma directa
 * invocando el {@code @Scheduled} real de {@link LimpiezaIdempotenciaJob}, no solo confiando en
 * que la suite completa no tuvo efectos secundarios inesperados.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@Transactional
class JobsDeshabilitadosPorDefectoTest {

    @Autowired
    private LimpiezaIdempotenciaJob job;

    @Autowired
    private PrIdempotenciaRepository prIdempotenciaRepository;

    @Autowired
    private SchedulerProperties schedulerProperties;

    @Test
    void bajoElPerfilLocalElJobQuedaDeshabilitadoYNoHaceNada() {
        assertThat(schedulerProperties.getLimpiezaIdempotencia().isEnabled()).isFalse();

        PrIdempotencia vencida = new PrIdempotencia();
        vencida.setClave("deberia-sobrevivir");
        vencida.setAlcance("TEST_DESHABILITADO");
        vencida.setHuellaPeticion("b".repeat(64));
        vencida.setExpiraEn(LocalDateTime.now().minusHours(1));
        prIdempotenciaRepository.saveAndFlush(vencida);

        job.ejecutar();

        assertThat(prIdempotenciaRepository.findById(vencida.getId())).isPresent();
    }
}
