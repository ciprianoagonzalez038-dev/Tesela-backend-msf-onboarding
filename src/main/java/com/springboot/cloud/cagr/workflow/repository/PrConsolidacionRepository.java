package com.springboot.cloud.cagr.workflow.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.springboot.cloud.cagr.workflow.domain.PrConsolidacion;

public interface PrConsolidacionRepository extends JpaRepository<PrConsolidacion, Long> {

    Optional<PrConsolidacion> findByInstanciaId(String instanciaId);

    List<PrConsolidacion> findByEstadoIdOrderByIdDesc(Long estadoId);
}
