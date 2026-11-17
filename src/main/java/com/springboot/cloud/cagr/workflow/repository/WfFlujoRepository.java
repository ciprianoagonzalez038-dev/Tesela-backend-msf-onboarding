package com.springboot.cloud.cagr.workflow.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.springboot.cloud.cagr.workflow.domain.WfFlujo;

public interface WfFlujoRepository extends JpaRepository<WfFlujo, Long> {

    Optional<WfFlujo> findByCodigo(String codigo);

    /** Usado por AdminFlowController: GET /flujos, listado administrativo completo. */
    List<WfFlujo> findAllByOrderByCodigoAsc();
}
