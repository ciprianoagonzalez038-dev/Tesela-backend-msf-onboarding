package com.springboot.cloud.cagr.workflow.engine.model;

/**
 * Resultado de {@code InstanceRestartService.detectarYReemplazar}.
 *
 * @param instanciasReemplazadas cuantas instancias previas se marcaron REEMPLAZADA
 * @param instanciaVinculadaId id de la instancia mas reciente a la que quedo enlazada la nueva
 *         via {@code instancia_reemplazada_id}; {@code null} si no se reemplazo ninguna
 */
public record ReinicioResultado(int instanciasReemplazadas, String instanciaVinculadaId) {

    public static ReinicioResultado sinReemplazo() {
        return new ReinicioResultado(0, null);
    }
}
