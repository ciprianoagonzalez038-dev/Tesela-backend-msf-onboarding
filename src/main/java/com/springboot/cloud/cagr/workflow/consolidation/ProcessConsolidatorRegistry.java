package com.springboot.cloud.cagr.workflow.consolidation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.exception.ConsolidatorNotFoundException;

/**
 * Indice en memoria de todos los {@link ProcessConsolidator} descubiertos
 * por Spring, por {@code flujoCodigo()}. Mismo patron que
 * {@code StepActionRegistry}: falla al arrancar si hay claves duplicadas;
 * {@link #resolve(String)} lanza si no existe (no devuelve {@code Optional}).
 */
@Component
public class ProcessConsolidatorRegistry {

    private final Map<String, ProcessConsolidator> consolidadoresPorFlujo;

    public ProcessConsolidatorRegistry(List<ProcessConsolidator> consolidadores) {
        Map<String, ProcessConsolidator> indice = new HashMap<>();
        for (ProcessConsolidator consolidador : consolidadores) {
            ProcessConsolidator existente = indice.putIfAbsent(consolidador.flujoCodigo(), consolidador);
            if (existente != null) {
                throw new IllegalStateException(
                        "ProcessConsolidator duplicado para el flujo '" + consolidador.flujoCodigo() + "': "
                                + existente.getClass().getName() + " y " + consolidador.getClass().getName());
            }
        }
        this.consolidadoresPorFlujo = Map.copyOf(indice);
    }

    /** Resolucion estricta: lanza {@link ConsolidatorNotFoundException} si no existe. */
    public ProcessConsolidator resolve(String flujoCodigo) {
        ProcessConsolidator consolidador = consolidadoresPorFlujo.get(flujoCodigo);
        if (consolidador == null) {
            throw new ConsolidatorNotFoundException(flujoCodigo);
        }
        return consolidador;
    }
}
