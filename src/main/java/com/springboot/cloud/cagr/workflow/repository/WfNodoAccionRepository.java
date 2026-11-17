package com.springboot.cloud.cagr.workflow.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.springboot.cloud.cagr.workflow.domain.WfNodoAccion;

public interface WfNodoAccionRepository extends JpaRepository<WfNodoAccion, Long> {

    List<WfNodoAccion> findByNodoIdAndMomentoIdAndActivoTrueOrderByOrdenAsc(Long nodoId, Long momentoId);

    List<WfNodoAccion> findByNodoIdInAndActivoTrue(List<Long> nodoIds);

    /** Todas las acciones (activas o no) de un conjunto de nodos — para clonar una version con fidelidad completa. */
    List<WfNodoAccion> findByNodoIdIn(List<Long> nodoIds);

    /** Todas las acciones (activas o no) de UN nodo, para la vista administrativa (CRUD de acciones, GET). */
    List<WfNodoAccion> findByNodoIdOrderByOrdenAsc(Long nodoId);
}
