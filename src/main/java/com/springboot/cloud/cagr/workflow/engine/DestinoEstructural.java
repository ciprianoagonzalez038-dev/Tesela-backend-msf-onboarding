package com.springboot.cloud.cagr.workflow.engine;

/**
 * Resultado de {@link ClonadoEstructuralService#resolver}: la version REAL sobre la que aplicar
 * un cambio estructural -- la original si ya estaba en BORRADOR, o un clon nuevo si no.
 * Compartido por {@code NodoAdminService} y {@code AccionAdminService}: ambos CRUDs (nodos y
 * acciones) deben clonar bajo exactamente el mismo criterio, o el wizard veria comportamientos
 * distintos segun que edite.
 */
public record DestinoEstructural(Long versionId, boolean borradorCreado, long instanciasEnCursoVersionOrigen) {
}
