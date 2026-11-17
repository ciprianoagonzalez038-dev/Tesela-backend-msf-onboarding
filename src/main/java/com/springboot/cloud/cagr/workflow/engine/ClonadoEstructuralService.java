package com.springboot.cloud.cagr.workflow.engine;

import org.springframework.stereotype.Service;

import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.exception.FlowNotFoundException;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;

/**
 * Decide si un cambio ESTRUCTURAL se aplica directo sobre {@code flujoVersionId} (ya esta en
 * BORRADOR) o si primero hay que clonar ({@code FlowPublicationService.clonarVersion}) --
 * extraido de {@code NodoAdminService} (que fue el primero en necesitarlo) para que
 * {@code AccionAdminService} (CRUD de acciones) use exactamente el mismo criterio: la logica de
 * "¿clono o aplico directo?" es la pieza con mas riesgo de quedar desincronizada si cada CRUD la
 * reimplementara por su cuenta (ver CLAUDE.md, "CRUD de acciones").
 *
 * <p><b>Clona si la version no esta en BORRADOR</b> -- extendido a {@code PUBLICADA} Y {@code
 * RETIRADA}: una version {@code RETIRADA} puede seguir teniendo instancias en curso,
 * {@code publicar()} nunca las toca (confirmado via {@code PrInstancia.nodoActual}, una FK
 * estable que un clon -- filas nuevas -- nunca afecta).</p>
 */
@Service
public class ClonadoEstructuralService {

    private final WfFlujoVersionRepository wfFlujoVersionRepository;
    private final PrInstanciaRepository prInstanciaRepository;
    private final CatalogService catalogService;
    private final FlowPublicationService flowPublicationService;

    public ClonadoEstructuralService(
            WfFlujoVersionRepository wfFlujoVersionRepository,
            PrInstanciaRepository prInstanciaRepository,
            CatalogService catalogService,
            FlowPublicationService flowPublicationService) {
        this.wfFlujoVersionRepository = wfFlujoVersionRepository;
        this.prInstanciaRepository = prInstanciaRepository;
        this.catalogService = catalogService;
        this.flowPublicationService = flowPublicationService;
    }

    public DestinoEstructural resolver(Long flujoVersionId, String usuario, String notasCambio) {
        WfFlujoVersion version = wfFlujoVersionRepository.findById(flujoVersionId)
                .orElseThrow(() -> new FlowNotFoundException("No existe wf_flujo_version con id " + flujoVersionId));
        String estado = catalogService.codigoPorId(version.getEstadoId());
        if (CatalogCodes.BORRADOR.equals(estado)) {
            return new DestinoEstructural(flujoVersionId, false, 0);
        }

        long enCurso = prInstanciaRepository.countByFlujoVersionIdAndCompletadoEnIsNull(flujoVersionId);
        WfFlujoVersion clon = flowPublicationService.clonarVersion(flujoVersionId, usuario, notasCambio);
        return new DestinoEstructural(clon.getId(), true, enCurso);
    }
}
