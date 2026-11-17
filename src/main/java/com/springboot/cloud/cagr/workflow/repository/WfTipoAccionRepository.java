package com.springboot.cloud.cagr.workflow.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.springboot.cloud.cagr.workflow.domain.WfTipoAccion;

public interface WfTipoAccionRepository extends JpaRepository<WfTipoAccion, Long> {

    Optional<WfTipoAccion> findByHandlerKey(String handlerKey);

    List<WfTipoAccion> findAllByOrderByOrdenAsc();

    List<WfTipoAccion> findByEstadoIdOrderByOrdenAsc(Long estadoId);
}
