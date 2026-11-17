package com.springboot.cloud.cagr.workflow.scheduler;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.springboot.cloud.cagr.workflow.domain.PrInstancia;
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.engine.TerminalStateResolver;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaClaveRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;

/**
 * Purga selectiva de datos personales (Ley 1581 de Colombia, ver CLAUDE.md "Retención de datos")
 * — companion transaccional de {@link PurgaDatosPersonalesJob}. Vive en un bean DISTINTO del job
 * (que solo tiene el {@code @Scheduled}) por el mismo motivo que las extensiones de
 * {@code WorkflowEngine} para los jobs 1/2: si el trabajo transaccional viviera en la misma clase
 * que el bucle del job, la auto-invocacion saltaria el proxy AOP de Spring y {@code @Transactional}
 * se ignoraria en silencio.
 */
@Service
public class DataRetentionService {

    private static final Logger log = LoggerFactory.getLogger(DataRetentionService.class);

    private final PrInstanciaRepository prInstanciaRepository;
    private final PrNodoInstanciaRepository prNodoInstanciaRepository;
    private final PrInstanciaClaveRepository prInstanciaClaveRepository;
    private final TerminalStateResolver terminalStateResolver;

    public DataRetentionService(
            PrInstanciaRepository prInstanciaRepository,
            PrNodoInstanciaRepository prNodoInstanciaRepository,
            PrInstanciaClaveRepository prInstanciaClaveRepository,
            TerminalStateResolver terminalStateResolver) {
        this.prInstanciaRepository = prInstanciaRepository;
        this.prNodoInstanciaRepository = prNodoInstanciaRepository;
        this.prInstanciaClaveRepository = prInstanciaClaveRepository;
        this.terminalStateResolver = terminalStateResolver;
    }

    /**
     * Purga UN lote de instancias terminales vencidas en retencion. Por cada una: pone {@code NULL}
     * {@code salida_json}/{@code entrada_json} de sus {@code pr_nodo_instancia} y borra sus
     * {@code pr_instancia_clave} — NUNCA borra la fila {@code pr_instancia} (conserva id, fechas,
     * estado, flujo_version_id como registro estadistico) ni toca {@code pr_consentimiento} (retencion
     * propia, ver CLAUDE.md) ni {@code pr_evento_token} (solo contiene un hash, no dato personal en
     * claro).
     */
    @Transactional
    public int purgarLoteInstancias(int tamLote, int retencionDias) {
        Set<Long> estadosTerminalesIds = terminalStateResolver.resolverIdsEstadosTerminales();
        if (estadosTerminalesIds.isEmpty()) {
            log.warn("purgarLoteInstancias: no se pudo resolver ningun estado terminal; se omite el lote");
            return 0;
        }

        LocalDateTime corte = LocalDateTime.now().minusDays(retencionDias);
        List<PrInstancia> candidatas = prInstanciaRepository.seleccionarLoteParaPurgar(estadosTerminalesIds, corte, tamLote);

        for (PrInstancia instancia : candidatas) {
            List<PrNodoInstancia> pasos = prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instancia.getId());
            for (PrNodoInstancia paso : pasos) {
                paso.setSalidaJson(null);
                paso.setEntradaJson(null);
            }
            prNodoInstanciaRepository.saveAll(pasos);

            long clavesBorradas = prInstanciaClaveRepository.deleteByInstanciaId(instancia.getId());

            log.info(
                    "Instancia '{}' purgada (Ley 1581): {} paso(s) sin datos, {} clave(s) de identidad eliminada(s)",
                    instancia.getId(), pasos.size(), clavesBorradas);
        }
        return candidatas.size();
    }
}
