package com.springboot.cloud.cagr.workflow.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.springboot.cloud.cagr.workflow.domain.WfTransicion;

public interface WfTransicionRepository extends JpaRepository<WfTransicion, Long> {

    List<WfTransicion> findByNodoOrigenIdOrderByOrdenEvaluacionAsc(Long nodoOrigenId);

    List<WfTransicion> findByFlujoVersionId(Long flujoVersionId);
}
