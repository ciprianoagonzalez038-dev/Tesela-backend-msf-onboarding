package com.springboot.cloud.cagr.workflow.infrastructure.catalogo;

import com.springboot.cloud.cagr.commons.catalogo.CatalogoCompletoPort;
import com.springboot.cloud.cagr.commons.catalogo.CatalogoRemoteClient;
import com.springboot.cloud.cagr.commons.catalogo.CatalogoRemotoException;
import com.springboot.cloud.cagr.commons.catalogo.dto.CatalogoItemDto;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Adapter de infraestructura de {@link CatalogoCompletoPort} — delega el transporte al
 * {@link CatalogoRemoteClient} que {@code ms-commons} ya auto-registra
 * ({@code CatalogoRemoteClientAutoConfiguration}, activa porque este microservicio ya
 * tiene {@code RestClient.Builder @LoadBalanced} propio y
 * {@code spring-cloud-starter-circuitbreaker-resilience4j} en el classpath — ver
 * {@code config/RestClientConfig}).
 *
 * <p>Delegación 1:1, sin traducir el fallo: {@link CatalogoRemotoException} se deja
 * propagar tal cual — es {@code RemoteCatalogServiceImpl} quien decide qué significa
 * "no pude precargar el catálogo" (conservar lo anterior, loguear WARN), no este
 * adapter. Mismo criterio que documenta {@code ms-commons/CLAUDE.md}: el transporte se
 * comparte, la estrategia de fallo no.</p>
 */
@Component
public class ListadoCompletoLookupAdapter implements CatalogoCompletoPort {

    private final CatalogoRemoteClient catalogoRemoteClient;

    public ListadoCompletoLookupAdapter(CatalogoRemoteClient catalogoRemoteClient) {
        this.catalogoRemoteClient = catalogoRemoteClient;
    }

    @Override
    public List<CatalogoItemDto> findAll() {
        return catalogoRemoteClient.findAll();
    }
}
