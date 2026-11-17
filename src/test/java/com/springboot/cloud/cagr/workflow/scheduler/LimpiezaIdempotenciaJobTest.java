package com.springboot.cloud.cagr.workflow.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.domain.PrIdempotencia;
import com.springboot.cloud.cagr.workflow.repository.PrIdempotenciaRepository;

/**
 * Job 4 con el habilitado forzado a {@code true} — bajo el perfil {@code local} por defecto
 * (ver {@code application-local.properties}) los 4 jobs quedan deshabilitados, asi que probar el
 * {@code @Scheduled} real (no solo el repositorio) requiere este override explicito. No usa
 * {@code REQUIRES_NEW} en ningun punto de la cadena, asi que {@code @Transactional} en la clase
 * es suficiente — rollback automatico.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@TestPropertySource(properties = "JOB_LIMPIEZA_IDEMPOTENCIA_HABILITADO=true")
@Transactional
class LimpiezaIdempotenciaJobTest {

    @Autowired
    private LimpiezaIdempotenciaJob job;

    @Autowired
    private PrIdempotenciaRepository prIdempotenciaRepository;

    @Autowired
    private JobStatusRegistry jobStatusRegistry;

    private void plantar(String clave, LocalDateTime expiraEn) {
        PrIdempotencia fila = new PrIdempotencia();
        fila.setClave(clave);
        fila.setAlcance("TEST_LIMPIEZA");
        fila.setHuellaPeticion("a".repeat(64));
        fila.setExpiraEn(expiraEn);
        prIdempotenciaRepository.saveAndFlush(fila);
    }

    @Test
    void eliminaSoloLasFilasVencidasYActualizaElRegistroDeEstado() {
        plantar("vencida-1", LocalDateTime.now().minusHours(1));
        plantar("vencida-2", LocalDateTime.now().minusMinutes(1));
        plantar("vigente", LocalDateTime.now().plusHours(1));

        job.ejecutar();

        List<PrIdempotencia> restantes = prIdempotenciaRepository.findAll().stream()
                .filter(f -> "TEST_LIMPIEZA".equals(f.getAlcance()))
                .toList();
        assertThat(restantes).hasSize(1);
        assertThat(restantes.get(0).getClave()).isEqualTo("vigente");

        JobStatusSnapshot snapshot = jobStatusRegistry.todos().stream()
                .filter(s -> s.jobId().equals(JobStatusRegistry.LIMPIEZA_IDEMPOTENCIA))
                .findFirst().orElseThrow();
        assertThat(snapshot.ultimaEjecucion()).isNotNull();
        assertThat(snapshot.habilitado()).isTrue();
        assertThat(snapshot.filasProcesadas()).isGreaterThanOrEqualTo(2);
    }
}
