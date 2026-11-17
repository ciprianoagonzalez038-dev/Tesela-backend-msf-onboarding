package com.springboot.cloud.cagr.workflow.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.springboot.cloud.cagr.workflow.domain.PrInstanciaClave;

public interface PrInstanciaClaveRepository extends JpaRepository<PrInstanciaClave, Long> {

    List<PrInstanciaClave> findByClaveTipoAndClaveValor(String claveTipo, String claveValor);

    /** Evita violar uq_pr_instancia_clave (instancia_id, clave_tipo) en un reintento sin idempotencyKey. */
    boolean existsByInstanciaIdAndClaveTipo(String instanciaId, String claveTipo);

    List<PrInstanciaClave> findByInstanciaId(String instanciaId);

    /** Usado por {@code DataRetentionService} en la purga selectiva (Ley 1581). */
    long deleteByInstanciaId(String instanciaId);
}
