package com.springboot.cloud.cagr.workflow.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.springboot.cloud.cagr.workflow.domain.PrIdempotencia;

public interface PrIdempotenciaRepository extends JpaRepository<PrIdempotencia, Long> {

    Optional<PrIdempotencia> findByAlcanceAndClave(String alcance, String clave);

    /** Limpieza de filas vencidas (TTL) — sin scheduler todavia; queda disponible para cuando se agregue uno. */
    int deleteByExpiraEnBefore(LocalDateTime limite);

    /**
     * Instancias con muchas filas de idempotencia desde {@code desde} (ver
     * {@code AdminAnomaliaController}) — un volumen anomalo aqui es la misma senal que dejo el
     * incidente de reenvio ilimitado (ver CLAUDE.md, "Desborde del contador de intentos").
     */
    @Query("""
            SELECT i.instancia.id AS instanciaId, COUNT(i) AS total
            FROM PrIdempotencia i
            WHERE i.creadoEn >= :desde AND i.instancia IS NOT NULL
            GROUP BY i.instancia.id
            HAVING COUNT(i) > :umbral
            ORDER BY COUNT(i) DESC
            """)
    List<ConteoIdempotenciaPorInstancia> contarPorInstanciaDesde(
            @Param("desde") LocalDateTime desde, @Param("umbral") long umbral);

    /** Proyeccion de {@link #contarPorInstanciaDesde}. */
    interface ConteoIdempotenciaPorInstancia {
        String getInstanciaId();

        Long getTotal();
    }
}
