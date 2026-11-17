package com.springboot.cloud.cagr.workflow.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.springboot.cloud.cagr.workflow.domain.WfTipoPaso;

public interface WfTipoPasoRepository extends JpaRepository<WfTipoPaso, Long> {

    Optional<WfTipoPaso> findByRenderKey(String renderKey);

    List<WfTipoPaso> findAllByOrderByOrdenAsc();

    List<WfTipoPaso> findByEstadoIdOrderByOrdenAsc(Long estadoId);
}
