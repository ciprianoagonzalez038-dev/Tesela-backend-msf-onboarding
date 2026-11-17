package com.springboot.cloud.cagr.workflow.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.springboot.cloud.cagr.workflow.domain.PrConsentimiento;

public interface PrConsentimientoRepository extends JpaRepository<PrConsentimiento, Long> {

    List<PrConsentimiento> findByInstanciaIdOrderByRegistradoEnAsc(String instanciaId);
}
