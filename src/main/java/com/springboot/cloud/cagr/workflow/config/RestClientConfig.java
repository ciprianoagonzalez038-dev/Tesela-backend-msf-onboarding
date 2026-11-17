package com.springboot.cloud.cagr.workflow.config;

import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Cliente HTTP hacia otros microservicios del ecosistema, resuelto por nombre lógico de
 * servicio via Eureka + Spring Cloud LoadBalancer — mismo patrón exacto que
 * {@code ms-usuario/config/RestClientConfig}. Este bean es la precondición que activa
 * {@code CatalogoRemoteClientAutoConfiguration}/{@code ParametrizacionRemoteClientAutoConfiguration}
 * de {@code ms-commons} (ambas exigen un {@code RestClient.Builder} ya expuesto por el
 * consumidor — ver su {@code CLAUDE.md}, "Consumo remoto genérico").
 *
 * <p>Timeouts cortos y explícitos: sin ellos, una respuesta lenta de un servicio remoto
 * quedaría colgada indefinidamente y el circuit breaker nunca la detectaría como fallo.</p>
 */
@Configuration
public class RestClientConfig {

    @Bean
    @LoadBalanced
    RestClient.Builder loadBalancedRestClientBuilder() {
        ClientHttpRequestFactory requestFactory = ClientHttpRequestFactoryBuilder.detect()
                .build(ClientHttpRequestFactorySettings.defaults()
                        .withConnectTimeout(Duration.ofSeconds(2))
                        .withReadTimeout(Duration.ofSeconds(3)));

        return RestClient.builder().requestFactory(requestFactory);
    }
}
