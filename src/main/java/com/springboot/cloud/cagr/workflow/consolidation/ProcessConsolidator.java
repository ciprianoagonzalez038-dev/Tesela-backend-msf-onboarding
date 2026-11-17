package com.springboot.cloud.cagr.workflow.consolidation;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Implementacion por proceso del ETL que lleva el payload consolidado de una
 * instancia terminada a las tablas normalizadas del dominio (fuera del motor
 * de workflow, casi siempre en OTRO microservicio — ver
 * {@code OnboardingConsolidator} para el patron de llamada remota
 * pendiente). Una implementacion por {@code wf_flujo.codigo}, indexada por
 * {@link ProcessConsolidatorRegistry}.
 */
public interface ProcessConsolidator {

    /** {@code wf_flujo.codigo} que esta implementacion consolida (ej. {@code "ONBOARDING"}). */
    String flujoCodigo();

    /**
     * @param payload documento ensamblado por {@code PayloadAssembler}
     * @param instanciaId id de la {@code pr_instancia} que se esta consolidando
     * @param entidadesPrevias {@code entidades_creadas} de un intento anterior (vacio si es el primero) —
     *         permite que un reintento tras fallo parcial haga upsert en vez de duplicar registros
     */
    ConsolidationResult consolidar(JsonNode payload, String instanciaId, JsonNode entidadesPrevias);
}
