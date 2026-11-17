package com.springboot.cloud.cagr.workflow.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.springboot.cloud.cagr.workflow.domain.WfTipoAccionCampo;

public interface WfTipoAccionCampoRepository extends JpaRepository<WfTipoAccionCampo, Long> {

    List<WfTipoAccionCampo> findByTipoAccionIdOrderByOrdenAsc(Long tipoAccionId);

    List<WfTipoAccionCampo> findByTipoAccionIdIn(List<Long> tipoAccionIds);
}
