package com.springboot.cloud.cagr.workflow.engine;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.PrInstancia;
import com.springboot.cloud.cagr.workflow.domain.PrInstanciaClave;
import com.springboot.cloud.cagr.workflow.engine.model.ReinicioResultado;
import com.springboot.cloud.cagr.workflow.exception.InstanceNotFoundException;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaClaveRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;

/**
 * Detecta reinicio de proceso por identidad: si las claves recien indexadas de una instancia
 * (correo, telefono, ...) coinciden con las de otra(s) instancia(s) todavia activas del MISMO
 * flujo, las marca REEMPLAZADA y enlaza la instancia nueva a la mas reciente.
 *
 * <p><b>Regla de negocio explicita:</b> el reinicio crea instancia nueva y DESCARTA la previa —
 * el usuario repite todo el flujo desde cero, incluidas verificaciones ya superadas (correo
 * validado, OTP verificado). No es una limitacion tecnica: el modelo ya soporta reanudacion
 * parcial si se decide cambiar esta politica (bastaria con no reemplazar y reposicionar
 * {@code nodo_actual_id} de la instancia existente en vez de crear una nueva) — hoy se elige
 * deliberadamente el camino simple.</p>
 */
@Service
public class InstanceRestartService {

    private static final Logger log = LoggerFactory.getLogger(InstanceRestartService.class);

    private final PrInstanciaClaveRepository prInstanciaClaveRepository;
    private final PrInstanciaRepository prInstanciaRepository;
    private final CatalogService catalogService;
    private final TerminalStateResolver terminalStateResolver;
    private final WorkflowInstanceProperties workflowInstanceProperties;

    public InstanceRestartService(
            PrInstanciaClaveRepository prInstanciaClaveRepository,
            PrInstanciaRepository prInstanciaRepository,
            CatalogService catalogService,
            TerminalStateResolver terminalStateResolver,
            WorkflowInstanceProperties workflowInstanceProperties) {
        this.prInstanciaClaveRepository = prInstanciaClaveRepository;
        this.prInstanciaRepository = prInstanciaRepository;
        this.catalogService = catalogService;
        this.terminalStateResolver = terminalStateResolver;
        this.workflowInstanceProperties = workflowInstanceProperties;
    }

    @Transactional
    public ReinicioResultado detectarYReemplazar(String instanciaNuevaId, Map<String, String> claves) {
        if (claves == null || claves.isEmpty()) {
            return ReinicioResultado.sinReemplazo();
        }

        PrInstancia nueva = prInstanciaRepository.findById(instanciaNuevaId)
                .orElseThrow(() -> new InstanceNotFoundException("No existe una instancia con id '" + instanciaNuevaId + "'"));
        Long flujoIdNueva = nueva.getFlujoVersion().getFlujo().getId();

        Set<Long> estadosTerminalesIds = terminalStateResolver.resolverIdsEstadosTerminales();

        // LinkedHashMap para preservar el orden en que aparecen las claves — no afecta la
        // correctitud (se ordena explicitamente por creadoEn mas abajo), solo hace el
        // comportamiento mas predecible al leer logs.
        Map<String, PrInstancia> candidatasPorId = new LinkedHashMap<>();
        for (Map.Entry<String, String> clave : claves.entrySet()) {
            List<PrInstanciaClave> filas = prInstanciaClaveRepository.findByClaveTipoAndClaveValor(clave.getKey(), clave.getValue());
            for (PrInstanciaClave fila : filas) {
                PrInstancia candidata = fila.getInstancia();
                if (!candidata.getId().equals(instanciaNuevaId)) {
                    candidatasPorId.putIfAbsent(candidata.getId(), candidata);
                }
            }
        }

        List<PrInstancia> aReemplazar = candidatasPorId.values().stream()
                // Solo instancias del MISMO flujo — dos flujos distintos que compartan por
                // casualidad un valor de clave de identidad no deben cruzarse.
                .filter(c -> c.getFlujoVersion().getFlujo().getId().equals(flujoIdNueva))
                .filter(c -> !estadosTerminalesIds.contains(c.getEstadoId()))
                .sorted(Comparator.comparing(PrInstancia::getCreadoEn).reversed())
                .toList();

        if (aReemplazar.isEmpty()) {
            return ReinicioResultado.sinReemplazo();
        }

        String raizCodigo = catalogService.codigoPorId(nueva.getFlujoVersion().getFlujo().getCatalogoEstadosRootId());
        Long estadoReemplazadaId = catalogService.idPorCodigo(raizCodigo, workflowInstanceProperties.getEstadoReemplazada());

        for (PrInstancia candidata : aReemplazar) {
            candidata.setEstadoId(estadoReemplazadaId);
            prInstanciaRepository.save(candidata);
        }

        PrInstancia masReciente = aReemplazar.get(0);
        nueva.setInstanciaReemplazada(masReciente);
        prInstanciaRepository.save(nueva);

        log.info(
                "Reinicio de proceso: instancia '{}' reemplazo {} instancia(s) previa(s) por coincidencia de identidad; enlazada a '{}'",
                instanciaNuevaId, aReemplazar.size(), masReciente.getId());

        return new ReinicioResultado(aReemplazar.size(), masReciente.getId());
    }
}
