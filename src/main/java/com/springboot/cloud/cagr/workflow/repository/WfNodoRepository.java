package com.springboot.cloud.cagr.workflow.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.springboot.cloud.cagr.workflow.domain.WfNodo;

public interface WfNodoRepository extends JpaRepository<WfNodo, Long> {

    List<WfNodo> findByFlujoVersionIdOrderByNivelAscOrdenAsc(Long flujoVersionId);

    /**
     * Mismo orden que {@link #findByFlujoVersionIdOrderByNivelAscOrdenAsc}, pero excluyendo
     * nodos {@code activo=false} -- el punto de entrada real para todo lo que trata un nodo
     * inactivo como ausente del arbol logico ({@code FlowDefinitionService},
     * {@code FlowValidationService}). {@code FlowPublicationService.clonarVersion} sigue usando
     * la variante SIN filtrar a proposito (ver CLAUDE.md, "clonarVersion copia activo sin
     * filtrar") -- un clon debe preservar tambien los nodos desactivados.
     */
    List<WfNodo> findByFlujoVersionIdAndActivoTrueOrderByNivelAscOrdenAsc(Long flujoVersionId);

    Optional<WfNodo> findByFlujoVersionIdAndCodigo(Long flujoVersionId, String codigo);

    List<WfNodo> findByNodoPadreIdOrderByOrdenAsc(Long nodoPadreId);

    /**
     * Hermanos ACTIVOS de un padre, en orden -- usado por {@code WfNodoArbolService} para
     * calcular el {@code orden} de insercion/reactivacion (al final de esta lista) y para
     * renumerar tras una desactivacion/movimiento (ver CLAUDE.md, "CRUD de nodos"). Distinta
     * de {@link #findByNodoPadreIdOrderByOrdenAsc}, que trae tambien los inactivos y la usa
     * {@code mover} para recalcular el subarbol completo.
     */
    List<WfNodo> findByNodoPadreIdAndActivoTrueOrderByOrdenAsc(Long nodoPadreId);

    /**
     * Arbol completo (solo nodos ACTIVOS) de una version de flujo, ordenado en profundidad.
     * Texto exacto de {@code ./sql/consultas/arbol_flujo_version.sql} — no
     * reescribir a mano; si esa consulta cambia, actualizar ambos lugares.
     */
    @Query(nativeQuery = true, value = """
            WITH RECURSIVE arbol_nodo AS (
                SELECT n.id, n.flujo_version_id, n.nodo_padre_id, n.codigo,
                       n.tipo_nodo_id, n.nombre, n.orden, n.ruta, n.nivel,
                       CAST(LPAD(n.orden, 5, '0') AS CHAR(500)) AS ruta_orden
                FROM wf_nodo n
                WHERE n.flujo_version_id = :flujoVersionId
                  AND n.nodo_padre_id IS NULL
                  AND n.activo = 1
                UNION ALL
                SELECT h.id, h.flujo_version_id, h.nodo_padre_id, h.codigo,
                       h.tipo_nodo_id, h.nombre, h.orden, h.ruta, h.nivel,
                       CONCAT(a.ruta_orden, '.', LPAD(h.orden, 5, '0'))
                FROM wf_nodo h
                INNER JOIN arbol_nodo a ON h.nodo_padre_id = a.id
                WHERE h.flujo_version_id = :flujoVersionId
                  AND h.activo = 1
            )
            SELECT * FROM arbol_nodo ORDER BY ruta_orden
            """)
    List<WfNodoArbolProjection> findArbolOrdenado(@Param("flujoVersionId") Long flujoVersionId);
}
