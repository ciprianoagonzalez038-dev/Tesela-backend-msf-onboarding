package com.springboot.cloud.cagr.workflow.engine;

import java.util.HashSet;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.exception.CatalogCodeNotFoundException;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoRepository;

/**
 * Resuelve los ids de {@code listados} que cuentan como estado TERMINAL de una instancia, para
 * TODOS los flujos existentes. Los codigos terminales ({@link WorkflowInstanceProperties#getEstadosTerminales()})
 * son una convencion configurada, no un dato que el motor pueda derivar de {@code listados} (no
 * hay columna de metadatos disponible ni permitida de tocar en filas existentes) — este resolver
 * es el unico lugar que traduce esa convencion a ids concretos, contra el catalogo REAL de cada
 * {@code wf_flujo} (via {@code catalogoEstadosRootId}), para no hardcodear ningun codigo de
 * proceso en el motor.
 *
 * <p>Si un flujo no define alguno de los codigos configurados en su catalogo, ese codigo se
 * ignora para ESE flujo (no todos los flujos tienen por que compartir exactamente el mismo
 * vocabulario de estados terminales).</p>
 */
@Component
public class TerminalStateResolver {

    private final WfFlujoRepository wfFlujoRepository;
    private final CatalogService catalogService;
    private final WorkflowInstanceProperties workflowInstanceProperties;

    public TerminalStateResolver(
            WfFlujoRepository wfFlujoRepository,
            CatalogService catalogService,
            WorkflowInstanceProperties workflowInstanceProperties) {
        this.wfFlujoRepository = wfFlujoRepository;
        this.catalogService = catalogService;
        this.workflowInstanceProperties = workflowInstanceProperties;
    }

    public Set<Long> resolverIdsEstadosTerminales() {
        Set<Long> ids = new HashSet<>();
        for (WfFlujo flujo : wfFlujoRepository.findAll()) {
            String raiz = catalogService.codigoPorId(flujo.getCatalogoEstadosRootId());
            for (String codigoTerminal : workflowInstanceProperties.getEstadosTerminales()) {
                try {
                    ids.add(catalogService.idPorCodigo(raiz, codigoTerminal));
                } catch (CatalogCodeNotFoundException e) {
                    // Este flujo no define ese estado terminal particular; se ignora para el.
                }
            }
        }
        return ids;
    }
}
