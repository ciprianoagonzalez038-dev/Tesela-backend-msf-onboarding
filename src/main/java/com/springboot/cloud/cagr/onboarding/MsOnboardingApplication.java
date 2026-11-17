package com.springboot.cloud.cagr.onboarding;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * {@code com.springboot.cloud.cagr.workflow} es un paquete hermano de este
 * (com.springboot.cloud.cagr.onboarding), no un subpaquete: el component-scan
 * por defecto de {@code @SpringBootApplication} no lo alcanza. Se declaran
 * aqui explicitamente el escaneo de entidades, de repositorios, y de los
 * demas beans (@Service/@Component) del motor de workflow — @EntityScan y
 * @EnableJpaRepositories NO cubren beans genericos como WorkflowEngine o
 * CatalogService, de ahi el @ComponentScan adicional.
 *
 * <p>{@code @EnableScheduling} habilita los jobs de {@code workflow.scheduler}
 * (expiracion, purga, limpieza de idempotencia), registrados dinamicamente por
 * {@code SchedulingConfig} (no {@code @Scheduled(cron = "${...}")}) con el cron/enabled/
 * batch-size resueltos en vivo desde ms-parametrizacion via {@code ConfigService} — ver
 * CLAUDE.md, "Configuracion de negocio remota". Bajo el perfil Spring {@code test}
 * ({@code StaticTestConfigServiceImpl}) los 4 quedan {@code enabled=false} hardcodeado, para
 * no disparar cron real durante la suite de pruebas sin depender de la red.</p>
 */
@SpringBootApplication
@EnableScheduling
@ComponentScan(basePackages = {"com.springboot.cloud.cagr.onboarding", "com.springboot.cloud.cagr.workflow"})
@EntityScan(basePackages = "com.springboot.cloud.cagr.workflow.domain")
@EnableJpaRepositories(basePackages = "com.springboot.cloud.cagr.workflow.repository")
public class MsOnboardingApplication {

	// Se ejecuta al cargar la clase -- ANTES de que Spring levante el contexto (JPA, jobs, etc.)
	// -- garantizado en todos los caminos de arranque (nativo, @SpringBootTest, Docker) sin
	// depender de flags -Duser.timezone=UTC que haya que replicar en cada mecanismo de arranque.
	// UTC de punta a punta: ver CLAUDE.md, "Desfase horario de 5 horas".
	static {
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
	}

	public static void main(String[] args) {
		SpringApplication.run(MsOnboardingApplication.class, args);
	}

}
