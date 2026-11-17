package com.springboot.cloud.cagr.workflow.web.dto;

/**
 * Progreso del paso actual dentro del flujo, para el stepper del
 * frontend. Se calcula sobre las hojas de tipo PASO del arbol (ver
 * {@code FlowTree.pasos()}), no sobre todos los nodos.
 *
 * @param indiceActual posicion 1-based entre los pasos PASO del flujo
 * @param total total de pasos PASO del flujo
 * @param codigoGrupo codigo del nodo GRUPO padre directo del paso actual (ej. {@code CONTACTO})
 * @param nombreGrupo nombre legible del mismo GRUPO padre
 */
public record PasoProgreso(int indiceActual, int total, String codigoGrupo, String nombreGrupo) {
}
