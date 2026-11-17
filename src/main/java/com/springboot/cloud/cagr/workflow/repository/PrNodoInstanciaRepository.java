package com.springboot.cloud.cagr.workflow.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;

public interface PrNodoInstanciaRepository extends JpaRepository<PrNodoInstancia, Long> {

    List<PrNodoInstancia> findByInstanciaIdOrderByIdAsc(String instanciaId);

    Optional<PrNodoInstancia> findTopByInstanciaIdAndNodoIdOrderBySecuenciaDesc(String instanciaId, Long nodoId);

    /** Filas con intentos anomalos (ver {@code AdminAnomaliaController}) — umbral configurable, ver {@code WorkflowStepProperties}. */
    List<PrNodoInstancia> findByIntentosGreaterThanEqualOrderByIntentosDesc(int umbral);

    /**
     * Lote de pasos vencidos (PENDIENTE/EN_PROCESO, expira_en pasado) cuya instancia SIGUE activa
     * (estado no terminal) para {@code WorkflowEngine.expirarLotePasosVencidos}. Mismo criterio
     * {@code FOR UPDATE SKIP LOCKED} nativo que {@code PrInstanciaRepository.seleccionarLoteExpiradas}
     * — ver su Javadoc.
     */
    @Query(nativeQuery = true, value = """
            SELECT ni.* FROM pr_nodo_instancia ni
            JOIN pr_instancia pi ON pi.id = ni.instancia_id
            WHERE ni.estado_id IN (:pendienteId, :enProcesoId)
              AND ni.expira_en < :ahora
              AND pi.estado_id NOT IN (:estadosTerminales)
            ORDER BY ni.expira_en ASC
            LIMIT :tamLote
            FOR UPDATE SKIP LOCKED
            """)
    List<PrNodoInstancia> seleccionarLotePasosVencidos(
            @Param("pendienteId") Long pendienteId,
            @Param("enProcesoId") Long enProcesoId,
            @Param("estadosTerminales") Set<Long> estadosTerminales,
            @Param("ahora") LocalDateTime ahora,
            @Param("tamLote") int tamLote);
}
