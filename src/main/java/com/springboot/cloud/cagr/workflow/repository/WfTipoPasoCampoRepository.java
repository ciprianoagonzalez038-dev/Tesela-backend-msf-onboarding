package com.springboot.cloud.cagr.workflow.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.springboot.cloud.cagr.workflow.domain.WfTipoPasoCampo;

public interface WfTipoPasoCampoRepository extends JpaRepository<WfTipoPasoCampo, Long> {

    List<WfTipoPasoCampo> findByTipoPasoIdOrderByOrdenAsc(Long tipoPasoId);

    List<WfTipoPasoCampo> findByTipoPasoIdIn(List<Long> tipoPasoIds);
}
