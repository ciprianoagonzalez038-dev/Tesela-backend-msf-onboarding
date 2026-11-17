package com.springboot.cloud.cagr.workflow.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;

public interface WfFlujoVersionRepository extends JpaRepository<WfFlujoVersion, Long> {

    Optional<WfFlujoVersion> findByFlujoIdAndEstadoId(Long flujoId, Long estadoId);

    Optional<WfFlujoVersion> findTopByFlujoIdOrderByVersionDesc(Long flujoId);

    /**
     * Version ESPECIFICA por numero -- a diferencia de {@link #findTopByFlujoIdOrderByVersionDesc},
     * no asume que la version mas alta es "la unica real". Usar esta cuando el llamador necesita
     * la v1 en particular (ej. fixtures de test), no "cualquiera que sea la mas reciente".
     */
    Optional<WfFlujoVersion> findByFlujoIdAndVersion(Long flujoId, Integer version);

    /** Usado por AdminFlowController: GET /flujos/{codigo}/versiones. */
    List<WfFlujoVersion> findByFlujoIdOrderByVersionDesc(Long flujoId);
}
