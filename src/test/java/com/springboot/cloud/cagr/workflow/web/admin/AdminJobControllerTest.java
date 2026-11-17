package com.springboot.cloud.cagr.workflow.web.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.scheduler.JobStatusRegistry;

/**
 * {@code GET /api/admin/jobs/estado} — {@link JobStatusRegistry} esta pre-sembrado con los 4
 * job-id conocidos al arrancar, con {@code habilitado=false} como placeholder ("aun no se sabe",
 * ver Javadoc de {@link JobStatusRegistry}) y {@code ultimaEjecucion=null} hasta que cada job
 * corra por primera vez.
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles({"local", "test"})
class AdminJobControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void devuelveLos4JobsPreSembradosDeshabilitadosPorDefecto() throws Exception {
        mockMvc.perform(get("/api/admin/jobs/estado"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[?(@.jobId=='expiracion-instancias')].habilitado").value(org.hamcrest.Matchers.contains(false)))
                .andExpect(jsonPath("$[?(@.jobId=='purga-datos-personales')].habilitado").value(org.hamcrest.Matchers.contains(false)));
    }
}
