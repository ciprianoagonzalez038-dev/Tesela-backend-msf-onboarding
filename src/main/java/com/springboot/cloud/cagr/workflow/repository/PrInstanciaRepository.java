package com.springboot.cloud.cagr.workflow.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.springboot.cloud.cagr.workflow.domain.PrInstancia;

public interface PrInstanciaRepository extends JpaRepository<PrInstancia, String> {

    /**
     * Cuenta de instancias sin terminar (nunca completadas) de una version -- usado por
     * {@code NodoAdminService} para informar cuantas instancias en curso quedan "congeladas"
     * en la version origen cuando un cambio estructural fuerza un clon (ver CLAUDE.md, "CRUD
     * de nodos"). {@code completado_en IS NULL} es la misma condicion derivada que ya usa
     * {@code seleccionarLoteParaPurgar} en espiritu, pero aqui expresada como conteo simple:
     * no hace falta filtrar por estado terminal, solo saber si el usuario todavia esta
     * transitando esa version.
     */
    long countByFlujoVersionIdAndCompletadoEnIsNull(Long flujoVersionId);

    /**
     * Lote de instancias vencidas (expira_en pasado, estado NO terminal) para
     * {@code WorkflowEngine.expirarLoteInstanciasVencidas}. {@code FOR UPDATE SKIP LOCKED} literal
     * (no {@code @Lock} + query hint) — mismo criterio que {@code WfNodoRepository.findArbolOrdenado}:
     * nativo cuando la abstraccion JPQL no cubre limpiamente lo que se necesita. Coordina las
     * replicas del microservicio entre si (ver CLAUDE.md, "Jobs programados") sin depender de
     * ninguna libreria de locking distribuido.
     */
    @Query(nativeQuery = true, value = """
            SELECT * FROM pr_instancia
            WHERE estado_id NOT IN (:estadosTerminales)
              AND expira_en < :ahora
            ORDER BY expira_en ASC
            LIMIT :tamLote
            FOR UPDATE SKIP LOCKED
            """)
    List<PrInstancia> seleccionarLoteExpiradas(
            @Param("estadosTerminales") Set<Long> estadosTerminales,
            @Param("ahora") LocalDateTime ahora,
            @Param("tamLote") int tamLote);

    /**
     * Lote de instancias terminales candidatas a purga (Ley 1581, ver
     * {@code DataRetentionService}): estado terminal, {@code actualizado_en} mas antiguo que el
     * periodo de retencion, y que TODAVIA tengan algo que purgar (no ya purgadas en una corrida
     * anterior) — ver CLAUDE.md, "Retencion de datos", para la discusion de por que se deriva esta
     * condicion en vez de usar una columna/estado dedicado.
     */
    @Query(nativeQuery = true, value = """
            SELECT * FROM pr_instancia pi
            WHERE pi.estado_id IN (:estadosTerminales)
              AND pi.actualizado_en < :corte
              AND (
                EXISTS (SELECT 1 FROM pr_instancia_clave c WHERE c.instancia_id = pi.id)
                OR EXISTS (
                    SELECT 1 FROM pr_nodo_instancia n
                    WHERE n.instancia_id = pi.id AND (n.salida_json IS NOT NULL OR n.entrada_json IS NOT NULL)
                )
              )
            ORDER BY pi.actualizado_en ASC
            LIMIT :tamLote
            FOR UPDATE SKIP LOCKED
            """)
    List<PrInstancia> seleccionarLoteParaPurgar(
            @Param("estadosTerminales") Set<Long> estadosTerminales,
            @Param("corte") LocalDateTime corte,
            @Param("tamLote") int tamLote);
}
