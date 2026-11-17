package com.springboot.cloud.cagr.workflow.engine.model;

import java.util.List;
import java.util.Map;

import com.springboot.cloud.cagr.workflow.domain.WfNodo;

/**
 * Arbol de nodos de una {@code wf_flujo_version} concreta, ya resuelto y
 * ordenado en profundidad. No es una entidad JPA: es el objeto de dominio
 * del motor que {@code FlowDefinitionService} construye y cachea.
 *
 * @param flujoVersionId id de la {@code wf_flujo_version} de origen
 * @param nodos todos los nodos (GRUPO y PASO), en orden de profundidad completo
 * @param pasos solo las hojas de tipo PASO, en el mismo orden — es el recorrido real de ejecucion
 * @param porCodigo indice por {@code codigo} de nodo
 * @param porId indice por id de nodo
 */
public record FlowTree(
        Long flujoVersionId,
        List<WfNodo> nodos,
        List<WfNodo> pasos,
        Map<String, WfNodo> porCodigo,
        Map<Long, WfNodo> porId) {
}
